package com.lk21.cinema

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Rational
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

class PlayerActivity : Activity() {
    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    }

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var cursor: CursorOverlayView
    private lateinit var progressBar: ProgressBar
    private lateinit var bufferingSpinner: ProgressBar
    private lateinit var pillView: TextView
    private lateinit var hudOverlay: PlayerHudOverlay

    // Pre-playback / Web Touch minimal chrome
    private lateinit var topBackBtn: FrameLayout
    private lateinit var topRightRow: LinearLayout
    private lateinit var exitWebTouchChip: LinearLayout
    private lateinit var controlsChip: LinearLayout
    private lateinit var quickBarScroll: HorizontalScrollView
    private lateinit var quickBar: LinearLayout

    // Active playback Mirunema Frontier OSD
    private lateinit var osdOverlay: FrameLayout
    private lateinit var osdTopBar: LinearLayout
    private lateinit var osdTitleView: TextView
    private lateinit var osdPrevBtn: LinearLayout
    private lateinit var osdNextBtn: LinearLayout
    private lateinit var osdSpeedBtn: LinearLayout
    private lateinit var osdSpeedText: TextView
    private lateinit var osdCenterRow: LinearLayout
    private lateinit var osdPlayPauseBtn: FrameLayout
    private lateinit var osdPlayPauseIcon: ImageView
    private lateinit var osdBottomBar: LinearLayout
    private lateinit var osdStateDot: View
    private lateinit var osdStateText: TextView
    private lateinit var osdTimeView: TextView
    private lateinit var osdSeekBar: SeekBar

    // Auto-next countdown card
    private lateinit var nextEpCard: LinearLayout
    private lateinit var nextEpLabel: TextView

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var movieTitle = "Mirunema"
    private var mediaLink = ""
    private var mediaTitle = ""
    private var mediaThumb = ""
    private var isSeries = false
    private var seasonKey = ""
    private var episodeNo = 0
    private var episodeTitle = ""
    private var episodeUrl = ""
    private var resumePositionMs = 0L
    private var pendingResumeSeek = false

    private var episodeUrls = listOf<String>()
    private var episodeTitles = listOf<String>()
    private var episodeNumbers = listOf<Int>()
    private var episodeIndex = 0

    private var serverNames = listOf<String>()
    private var serverUrls = listOf<String>()
    private var serverReferers = listOf<String>()
    private var serverIndex = 0
    @Volatile private var allowedBaseDomain = ""
    @Volatile private var usingIframeWrapper = false

    private var cursorMode = false
    private var isLandscape = true
    private var blockedCount = 0

    // Player runtime state
    private var hasControllableVideo = false
    private var webTouchPassthrough = false
    private var isVideoPlaying = false
    private var isBuffering = false
    private var stallHintShown = false
    private var currentPosMs = 0L
    private var currentDurMs = 0L
    private var userSeeking = false
    private var lastSaveAt = 0L
    private var speedIndex = 1
    private val speeds = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    private var nextEpShowing = false
    private var nextEpCancelled = false
    private var nextEpCountdown = 5
    private var autoStartAttempts = 0
    private var loadGeneration = 0

    private val handler = Handler(Looper.getMainLooper())
    private var lastDpadKey = 0
    private var dpadRepeatCount = 0
    private var lastBackDown = 0L

    private lateinit var audioManager: AudioManager
    private lateinit var gestureDetector: GestureDetector
    private var touchSlop = 24
    private var downX = 0f
    private var downY = 0f
    private var lastDragY = 0f
    private var dragMode = 0 // 0=none, 1=brightness, 2=volume (vertical only)
    private var doubleTapConsumed = false
    private var lastSideTapAt = 0L
    private var lastSideRight = false
    private var sideSeekAccumSec = 0
    private var currentBrightness = -1f
    private var volumeAcc = 0f

    private var seekStepSec = 10
    private var swipeGesturesOn = true
    private var doubleTapPauseOn = true
    private var autoNextOn = true
    private var rememberResumeOn = true
    private var strictShieldOn = true
    private var blockAdHostsOn = true

    private val hidePill = Runnable {
        pillView.animate().alpha(0f).setDuration(220).withEndAction {
            pillView.visibility = View.GONE
        }.start()
    }
    private val hidePrePlayChrome = Runnable {
        topBackBtn.animate().alpha(0f).setDuration(220).withEndAction {
            topBackBtn.visibility = View.GONE
        }.start()
        topRightRow.animate().alpha(0f).setDuration(220).withEndAction {
            topRightRow.visibility = View.GONE
        }.start()
    }
    private val hideOsd = Runnable {
        osdOverlay.animate().alpha(0f).setDuration(240).withEndAction {
            osdOverlay.visibility = View.GONE
        }.start()
    }
    private val autoStartRetry = object : Runnable {
        override fun run() {
            if (hasControllableVideo || webTouchPassthrough || isFinishing || isDestroyed) return
            if (autoStartAttempts >= 3) return
            autoStartAttempts++
            webView.evaluateJavascript(AdBlockFilter.AUTO_START_PLAY_JS) { raw ->
                val res = decodeJsString(raw)
                if (res != "PLAYING" && autoStartAttempts < 3 && !hasControllableVideo && !isFinishing && !isDestroyed) {
                    val delay = if (autoStartAttempts == 1) 750L else 1000L
                    handler.postDelayed(this, delay)
                }
            }
        }
    }
    private val nextEpTick = object : Runnable {
        override fun run() {
            if (!nextEpShowing || nextEpCancelled) return
            if (nextEpCountdown <= 0) {
                nextEpShowing = false
                nextEpCard.visibility = View.GONE
                switchEpisode(episodeIndex + 1)
                return
            }
            val nextNo = episodeNumbers.getOrNull(episodeIndex + 1) ?: (episodeIndex + 2)
            nextEpLabel.text = "Next Episode (E$nextNo) in ${nextEpCountdown}s"
            nextEpCountdown--
            handler.postDelayed(this, 1000L)
        }
    }
    private val statePoll = object : Runnable {
        override fun run() {
            pollPlayerState()
            handler.postDelayed(this, 500L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        autoLandscapeInit()

        movieTitle = intent.getStringExtra("title") ?: "Mirunema"
        mediaLink = intent.getStringExtra("mediaLink") ?: ""
        mediaTitle = intent.getStringExtra("mediaTitle") ?: movieTitle
        mediaThumb = intent.getStringExtra("thumbnail") ?: ""
        isSeries = intent.getBooleanExtra("isSeries", false)
        seasonKey = intent.getStringExtra("seasonKey") ?: ""
        episodeNo = intent.getIntExtra("episodeNo", 0)
        episodeTitle = intent.getStringExtra("episodeTitle") ?: ""
        episodeUrl = intent.getStringExtra("episodeUrl") ?: ""
        resumePositionMs = intent.getLongExtra("resumePositionMs", 0L)

        episodeUrls = intent.getStringArrayListExtra("episodeUrls") ?: emptyList()
        episodeTitles = intent.getStringArrayListExtra("episodeTitles") ?: emptyList()
        episodeNumbers = intent.getIntegerArrayListExtra("episodeNumbers") ?: emptyList()
        episodeIndex = intent.getIntExtra("episodeIndex", 0)

        serverNames = intent.getStringArrayListExtra("serverNames") ?: emptyList()
        serverUrls = intent.getStringArrayListExtra("serverUrls") ?: emptyList()
        serverReferers = intent.getStringArrayListExtra("serverReferers") ?: emptyList()
        serverIndex = intent.getIntExtra("serverIndex", 0).coerceIn(0, (serverUrls.size - 1).coerceAtLeast(0))

        cursorMode = UiStyle.isTv(this)
        seekStepSec = AppSettings.seekStepSeconds(this)
        swipeGesturesOn = AppSettings.swipeGesturesEnabled(this)
        doubleTapPauseOn = AppSettings.doubleTapCenterPause(this)
        autoNextOn = AppSettings.autoNextEpisode(this)
        rememberResumeOn = AppSettings.rememberResumePosition(this)
        strictShieldOn = AppSettings.strictPopupShield(this)
        blockAdHostsOn = AppSettings.blockAdHosts(this)
        DohNetwork.init(this)
        DohNetwork.prefetchUrls(serverUrls)

        val defSpeed = AppSettings.defaultSpeed(this)
        speedIndex = speeds.indices.minByOrNull { abs(speeds[it] - defSpeed) } ?: 1

        if (!rememberResumeOn) {
            resumePositionMs = 0L
        }
        pendingResumeSeek = resumePositionMs > 10_000L

        initGestures()
        buildViews()
        UiStyle.applySystemBarStyle(this)
        applyImmersiveMode()
        setupWebView()
        saveWatchRecord(resumePositionMs, 0L)
        loadActiveServer()
    }

    private fun dp(v: Int): Int = UiStyle.dp(this, v)

    private fun autoLandscapeInit() {
        if (!UiStyle.isTv(this) && AppSettings.autoLandscapeOnPlay(this)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            isLandscape = true
        } else if (!UiStyle.isTv(this)) {
            isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
    }

    private fun initGestures() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (hasControllableVideo && !webTouchPassthrough) {
                    if (osdOverlay.visibility == View.VISIBLE) {
                        hideOsdNow()
                    } else {
                        showOsd()
                    }
                    return true
                }
                if (topRightRow.visibility == View.VISIBLE) {
                    handler.removeCallbacks(hidePrePlayChrome)
                    hidePrePlayChrome.run()
                } else {
                    showPrePlayChrome(3800L)
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTapConsumed = true
                val w = root.width.toFloat().coerceAtLeast(1f)
                val x = e.x
                val now = SystemClock.uptimeMillis()
                when {
                    x < w * 0.28f -> {
                        sideSeekAccumSec = if (!lastSideRight && now - lastSideTapAt < 800L) {
                            sideSeekAccumSec + seekStepSec
                        } else seekStepSec
                        lastSideRight = false
                        lastSideTapAt = now
                        performSeekDelta(-seekStepSec, showSide = true, isRight = false, accumSec = sideSeekAccumSec)
                    }
                    x > w * 0.72f -> {
                        sideSeekAccumSec = if (lastSideRight && now - lastSideTapAt < 800L) {
                            sideSeekAccumSec + seekStepSec
                        } else seekStepSec
                        lastSideRight = true
                        lastSideTapAt = now
                        performSeekDelta(seekStepSec, showSide = true, isRight = true, accumSec = sideSeekAccumSec)
                    }
                    else -> {
                        if (doubleTapPauseOn) {
                            togglePlayPause()
                        }
                    }
                }
                return true
            }
        })
    }

    private fun performSeekDelta(deltaSec: Int, showSide: Boolean, isRight: Boolean, accumSec: Int) {
        if (currentDurMs > 0L) {
            val deltaMs = deltaSec * 1000L
            val maxPos = if (currentDurMs > 1000L) currentDurMs - 1000L else Long.MAX_VALUE
            currentPosMs = (currentPosMs + deltaMs).coerceIn(0L, maxPos)
            osdSeekBar.max = currentDurMs.toInt()
            osdSeekBar.progress = currentPosMs.toInt()
            osdTimeView.text = "${fmtTime(currentPosMs)} / ${fmtTime(currentDurMs)}"
        }
        webView.evaluateJavascript(AdBlockFilter.seekVideoJs(deltaSec), null)
        if (showSide) {
            hudOverlay.showSideSeek(isRight, accumSec)
        } else {
            hudOverlay.showCenterAction(if (deltaSec >= 0) "+${deltaSec}s" else "${deltaSec}s")
        }
    }

    private fun togglePlayPause() {
        webView.evaluateJavascript(AdBlockFilter.TOGGLE_PLAY_JS) { raw ->
            val state = decodeJsString(raw)
            when (state) {
                "PLAYING" -> {
                    isVideoPlaying = true
                    updateStateUi(playing = true)
                    if (osdOverlay.visibility == View.VISIBLE) showOsd()
                }
                "PAUSED" -> {
                    isVideoPlaying = false
                    updateStateUi(playing = false)
                    if (hasControllableVideo && !webTouchPassthrough) showOsd()
                }
            }
        }
    }

    private fun applyImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    private fun buildViews() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }

        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        cursor = CursorOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP)
        }

        bufferingSpinner = ProgressBar(this, null, android.R.attr.progressBarStyleLarge).apply {
            isIndeterminate = true
            isClickable = false
            isFocusable = false
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(UiStyle.ACCENT))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
        }

        pillView = TextView(this).apply {
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiStyle.fontMono(this@PlayerActivity, bold = true)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = UiStyle.roundedBox(this@PlayerActivity, "#E60A0A0B", UiStyle.ACCENT, 99, 1)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = dp(14)
                marginStart = dp(60)
            }
        }

        hudOverlay = PlayerHudOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Pre-playback / Web Touch minimal chrome
        topBackBtn = UiStyle.circleIconButton(
            this,
            R.drawable.ic_back,
            fillHex = "#CC141416",
            strokeHex = UiStyle.BORDER,
            tintHex = UiStyle.INK,
            sizeDp = 38,
            iconSizeDp = 19
        ) { finish() }.apply {
            isFocusable = false
            visibility = View.VISIBLE
            layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP or Gravity.START).apply {
                topMargin = dp(14)
                marginStart = dp(14)
            }
        }

        topRightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dp(14)
                marginEnd = dp(14)
            }
        }

        exitWebTouchChip = UiStyle.iconPillButton(
            this, R.drawable.ic_sliders, "OSD Mode",
            UiStyle.ACCENT, UiStyle.ACCENT, UiStyle.ACCENT_INK,
            iconSizeDp = 13, radiusDp = 99, padH = 12, padV = 6, textSizeSp = 11.5f, mono = true
        ) { setWebTouchMode(false) }.apply {
            isFocusable = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        }

        controlsChip = UiStyle.iconPillButton(
            this, R.drawable.ic_sliders, "Controls",
            "#CC141416", UiStyle.BORDER, UiStyle.INK,
            iconSizeDp = 14, radiusDp = 99, padH = 12, padV = 6, textSizeSp = 11.5f, mono = true
        ) { toggleQuickBar(quickBarScroll.visibility != View.VISIBLE) }.apply {
            isFocusable = false
        }

        topRightRow.addView(exitWebTouchChip)
        topRightRow.addView(controlsChip)

        quickBarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            background = UiStyle.roundedBox(this@PlayerActivity, "#F20A0A0B", UiStyle.BORDER, 12, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(14)
                marginStart = dp(12)
                marginEnd = dp(12)
            }
        }
        quickBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        quickBarScroll.addView(quickBar)
        rebuildQuickBar()

        buildOsdOverlay()
        buildNextEpisodeCard()

        root.addView(webView)
        root.addView(fullscreenContainer)
        root.addView(cursor)
        root.addView(progressBar)
        root.addView(bufferingSpinner)
        root.addView(pillView)
        root.addView(topBackBtn)
        root.addView(topRightRow)
        root.addView(quickBarScroll)
        root.addView(osdOverlay)
        root.addView(nextEpCard)
        root.addView(hudOverlay)
        setContentView(root)

        UiStyle.applyCutoutMargins(pillView, dp(60), dp(14), 0, 0)
        UiStyle.applyCutoutMargins(topBackBtn, dp(14), dp(14), 0, 0)
        UiStyle.applyCutoutMargins(topRightRow, 0, dp(14), dp(14), 0)
        UiStyle.applyCutoutMargins(quickBarScroll, dp(12), dp(14), dp(12), 0)
        UiStyle.applySafeInsets(this, osdOverlay, 0, 0, 0, 0)
    }

    private fun buildOsdOverlay() {
        osdOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar
        osdTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#DD0A0A0B"), Color.TRANSPARENT)
            )
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val osdBack = UiStyle.circleIconButton(
            this,
            R.drawable.ic_back,
            fillHex = "#D9141416",
            strokeHex = UiStyle.BORDER,
            tintHex = UiStyle.INK,
            sizeDp = 38,
            iconSizeDp = 19
        ) { finish() }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(10)
        }

        osdTitleView = TextView(this).apply {
            text = movieTitle
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = UiStyle.fontDisplayBold(this@PlayerActivity)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        osdPrevBtn = UiStyle.iconPillButton(
            this, R.drawable.ic_skip_prev, "Prev",
            "#D9141416", UiStyle.BORDER, UiStyle.INK,
            iconSizeDp = 13, radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            if (episodeIndex > 0) switchEpisode(episodeIndex - 1)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        osdNextBtn = UiStyle.iconPillButton(
            this, R.drawable.ic_skip_next, "Next",
            "#D9141416", UiStyle.BORDER, UiStyle.INK,
            iconSizeDp = 13, radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            if (episodeIndex < episodeUrls.lastIndex) switchEpisode(episodeIndex + 1)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        osdSpeedBtn = UiStyle.iconPillButton(
            this, null, "${speeds[speedIndex]}x",
            "#D9141416", UiStyle.BORDER, UiStyle.INK,
            radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            cycleSpeed()
            showOsd()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }
        osdSpeedText = osdSpeedBtn.getChildAt(0) as TextView

        val osdQualityBtn = UiStyle.iconPillButton(
            this, R.drawable.ic_sliders, "Quality",
            UiStyle.ACCENT_TINT, UiStyle.ACCENT, UiStyle.INK,
            iconSizeDp = 13, radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            openQualitySelector()
            showOsd()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        val osdServerBtn = UiStyle.iconPillButton(
            this, null, "Server",
            "#D9141416", UiStyle.BORDER, UiStyle.INK,
            radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            showServerPickerDialog()
        }.apply {
            visibility = if (serverNames.size > 1) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        val osdWebTouchBtn = UiStyle.iconPillButton(
            this, null, "CC / Touch",
            "#D9141416", UiStyle.BORDER, UiStyle.INK_2,
            radiusDp = 99, padH = 10, padV = 5, textSizeSp = 11f, mono = true
        ) {
            setWebTouchMode(true)
        }.apply {
            visibility = if (UiStyle.isTv(this@PlayerActivity)) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        val osdPipBtn = UiStyle.circleIconButton(
            this, R.drawable.ic_pip,
            fillHex = "#D9141416", strokeHex = UiStyle.BORDER, tintHex = UiStyle.INK,
            sizeDp = 34, iconSizeDp = 17
        ) { enterPipMode() }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginStart = dp(6)
            visibility = if (UiStyle.isTv(this@PlayerActivity)) View.GONE else View.VISIBLE
        }

        val osdRotateBtn = UiStyle.circleIconButton(
            this, R.drawable.ic_rotate,
            fillHex = "#D9141416", strokeHex = UiStyle.BORDER, tintHex = UiStyle.INK,
            sizeDp = 34, iconSizeDp = 17
        ) { toggleOrientation() }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginStart = dp(6)
            visibility = if (UiStyle.isTv(this@PlayerActivity)) View.GONE else View.VISIBLE
        }

        osdTopBar.addView(osdBack)
        osdTopBar.addView(osdTitleView)
        osdTopBar.addView(osdPrevBtn)
        osdTopBar.addView(osdNextBtn)
        osdTopBar.addView(osdSpeedBtn)
        osdTopBar.addView(osdQualityBtn)
        osdTopBar.addView(osdServerBtn)
        osdTopBar.addView(osdWebTouchBtn)
        osdTopBar.addView(osdPipBtn)
        osdTopBar.addView(osdRotateBtn)
        syncEpisodeButtons()

        // Center Transport Row (-Step, Play/Pause, +Step)
        osdCenterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        val rwBtn = UiStyle.circleIconButton(
            this, R.drawable.ic_rewind,
            fillHex = "#CC141416", strokeHex = UiStyle.BORDER, tintHex = UiStyle.INK,
            sizeDp = 46, iconSizeDp = 22
        ) {
            performSeekDelta(-seekStepSec, showSide = true, isRight = false, accumSec = seekStepSec)
            showOsd()
        }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(24)
        }

        osdPlayPauseBtn = FrameLayout(this).apply {
            isFocusable = true
            isClickable = true
            background = UiStyle.roundedBox(this@PlayerActivity, UiStyle.ACCENT, UiStyle.ACCENT, 99, 0)
            UiStyle.attachPressScale(this)
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            setOnClickListener {
                togglePlayPause()
                showOsd()
            }
        }
        osdPlayPauseIcon = UiStyle.iconView(this, R.drawable.ic_pause, 26, UiStyle.CTA_WHITE).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        }
        osdPlayPauseBtn.addView(osdPlayPauseIcon)

        val ffBtn = UiStyle.circleIconButton(
            this, R.drawable.ic_fast_forward,
            fillHex = "#CC141416", strokeHex = UiStyle.BORDER, tintHex = UiStyle.INK,
            sizeDp = 46, iconSizeDp = 22
        ) {
            performSeekDelta(seekStepSec, showSide = true, isRight = true, accumSec = seekStepSec)
            showOsd()
        }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginStart = dp(24)
        }

        osdCenterRow.addView(rwBtn)
        osdCenterRow.addView(osdPlayPauseBtn)
        osdCenterRow.addView(ffBtn)

        // Bottom Bar
        osdBottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.parseColor("#EE0A0A0B"), Color.TRANSPARENT)
            )
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val stateBadge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = UiStyle.roundedBox(this@PlayerActivity, UiStyle.ACCENT_TINT, UiStyle.ACCENT, 6, 1)
        }
        osdStateDot = View(this).apply {
            background = UiStyle.roundedBox(this@PlayerActivity, UiStyle.ACCENT_BRIGHT, UiStyle.ACCENT_BRIGHT, 99, 0)
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) }
        }
        osdStateText = TextView(this).apply {
            text = "PLAYING · ${speeds[speedIndex]}x"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiStyle.fontMono(this@PlayerActivity, bold = true)
        }
        stateBadge.addView(osdStateDot)
        stateBadge.addView(osdStateText)

        val metaSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        osdTimeView = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = UiStyle.fontMono(this@PlayerActivity, bold = true)
        }

        metaRow.addView(stateBadge)
        metaRow.addView(metaSpacer)
        metaRow.addView(osdTimeView)

        osdSeekBar = SeekBar(this).apply {
            isFocusable = false
            splitTrack = false
            progressDrawable = getDrawable(R.drawable.seekbar_mirunema_progress)
            thumb = getDrawable(R.drawable.seekbar_mirunema_thumb)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = (sb?.max ?: 0).toLong()
                        osdTimeView.text = "${fmtTime(progress.toLong())} / ${fmtTime(dur)}"
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    userSeeking = true
                    handler.removeCallbacks(hideOsd)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    userSeeking = false
                    val posMs = (sb?.progress ?: 0).toLong()
                    currentPosMs = posMs
                    webView.evaluateJavascript(
                        AdBlockFilter.seekToExactJs(posMs / 1000.0, preservePlay = true),
                        null
                    )
                    showOsd()
                }
            })
        }

        val hintView = TextView(this).apply {
            text = if (UiStyle.isTv(this@PlayerActivity)) {
                "OK: Play/Pause · D-Pad L/R: Seek +/-${seekStepSec}s · Back: Exit"
            } else {
                "Tap: Controls · 2x Tap Center: Pause · Sides: +/-${seekStepSec}s · Swipe L/R: Bright/Vol"
            }
            setTextColor(Color.parseColor(UiStyle.INK_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiStyle.fontMono(this@PlayerActivity)
        }

        osdBottomBar.addView(metaRow)
        osdBottomBar.addView(osdSeekBar)
        osdBottomBar.addView(hintView)

        osdOverlay.addView(osdTopBar)
        osdOverlay.addView(osdCenterRow)
        osdOverlay.addView(osdBottomBar)
    }

    private fun buildNextEpisodeCard() {
        nextEpCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = UiStyle.roundedBox(this@PlayerActivity, "#EE141416", UiStyle.BORDER, 12, 1)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                bottomMargin = dp(90)
                marginEnd = dp(24)
            }
        }
        nextEpLabel = TextView(this).apply {
            text = "Next Episode in 5s"
            setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiStyle.fontMono(this@PlayerActivity, bold = true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val nextActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelNextBtn = UiStyle.iconPillButton(
            this, null, "Cancel",
            UiStyle.SURFACE_2, UiStyle.BORDER, UiStyle.INK_2,
            radiusDp = 7, padH = 12, padV = 6, textSizeSp = 11.5f
        ) {
            nextEpCancelled = true
            nextEpShowing = false
            handler.removeCallbacks(nextEpTick)
            nextEpCard.visibility = View.GONE
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        }
        val playNextBtn = UiStyle.iconPillButton(
            this, R.drawable.ic_play, "Play Now",
            UiStyle.ACCENT, UiStyle.ACCENT, UiStyle.ACCENT_INK,
            iconSizeDp = 13, radiusDp = 7, padH = 12, padV = 6, textSizeSp = 11.5f
        ) {
            nextEpShowing = false
            nextEpCard.visibility = View.GONE
            switchEpisode(episodeIndex + 1)
        }
        nextActions.addView(cancelNextBtn)
        nextActions.addView(playNextBtn)
        nextEpCard.addView(nextEpLabel)
        nextEpCard.addView(nextActions)
    }

    private fun syncEpisodeButtons() {
        osdTitleView.text = movieTitle
        osdPrevBtn.visibility = if (episodeUrls.isNotEmpty() && episodeIndex > 0) View.VISIBLE else View.GONE
        osdNextBtn.visibility = if (episodeUrls.isNotEmpty() && episodeIndex < episodeUrls.lastIndex) View.VISIBLE else View.GONE
    }

    private fun loadActiveServer() {
        val url = serverUrls.getOrNull(serverIndex) ?: return
        val ref = serverReferers.getOrNull(serverIndex) ?: "https://videonode.de/"
        val serverName = serverNames.getOrNull(serverIndex) ?: "Server"
        allowedBaseDomain = AdBlockFilter.baseDomain(url)

        hasControllableVideo = false
        webTouchPassthrough = false
        isVideoPlaying = false
        isBuffering = false
        stallHintShown = false
        bufferingSpinner.visibility = View.GONE
        currentPosMs = 0L
        currentDurMs = 0L
        autoStartAttempts = 0
        loadGeneration++
        nextEpShowing = false
        nextEpCancelled = false
        handler.removeCallbacks(autoStartRetry)
        handler.removeCallbacks(nextEpTick)
        nextEpCard.visibility = View.GONE
        hideOsdNow()
        exitWebTouchChip.visibility = View.GONE
        syncEpisodeButtons()
        saveWatchRecord(resumePositionMs, 0L)

        // Wrap videonode.de-hosted embeds (CAST/P2P/HYDRAX) in an iframe under videonode.de origin
        // so document.referrer is populated (required by mfw09.org/Byse) and self===top checks pass.
        val needsWrapper = serverName.equals("CAST", true) ||
            serverName.equals("P2P", true) ||
            serverName.equals("HYDRAX", true) ||
            ref.contains("videonode.de", true) ||
            url.contains("playcdn", true) ||
            url.contains("abyss", true) ||
            url.contains("mfw09", true)
        usingIframeWrapper = needsWrapper

        if (needsWrapper) {
            val safeUrl = TextUtils.htmlEncode(url)
            val wrapperHtml = """
                <!doctype html>
                <html><head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body,iframe{margin:0;padding:0;width:100%;height:100%;border:0;background:#000;overflow:hidden;}</style>
                <script>
                window.__mState = null;
                window.__mQualities = '';
                window.__mSend = function(cmd, a1, a2) {
                  try {
                    var f = document.getElementById('mframe');
                    if (f && f.contentWindow) f.contentWindow.postMessage({ __mirunemaCmd: cmd, a1: a1, a2: a2 }, '*');
                  } catch(e) {}
                };
                window.addEventListener('message', function(e) {
                  var d = e && e.data;
                  if (!d || !d.__mirunema) return;
                  if (d.__mirunema === 'state') window.__mState = d;
                  else if (d.__mirunema === 'qualities') window.__mQualities = d.data || '';
                });
                </script>
                </head><body>
                <iframe id="mframe" src="$safeUrl" allowfullscreen webkitallowfullscreen mozallowfullscreen allow="autoplay; fullscreen; picture-in-picture" referrerpolicy="origin"></iframe>
                </body></html>
            """.trimIndent()
            webView.loadDataWithBaseURL(ref, wrapperHtml, "text/html", "UTF-8", null)
        } else {
            webView.loadUrl(url, mapOf("Referer" to ref))
        }

        showPill("$serverName · Starting…")
        showPrePlayChrome(4200L)
    }

    private fun setWebTouchMode(enabled: Boolean) {
        webTouchPassthrough = enabled
        if (enabled) {
            hideOsdNow()
            webView.evaluateJavascript(AdBlockFilter.SHOW_WEB_CONTROLS_JS, null)
            exitWebTouchChip.visibility = View.VISIBLE
            showPrePlayChrome(5000L)
            showPill("Web Touch enabled — tap OSD Mode to return")
        } else {
            exitWebTouchChip.visibility = View.GONE
            if (hasControllableVideo) {
                webView.evaluateJavascript(AdBlockFilter.HIDE_WEB_CONTROLS_JS, null)
                hidePrePlayChromeNow()
                showOsd()
            }
        }
    }

    private fun showPrePlayChrome(delayMs: Long = 3800L) {
        if (hasControllableVideo && !webTouchPassthrough) return
        handler.post {
            if (quickBarScroll.visibility == View.VISIBLE) return@post
            topBackBtn.animate().cancel()
            topBackBtn.alpha = 1f
            topBackBtn.visibility = View.VISIBLE
            topRightRow.animate().cancel()
            topRightRow.alpha = 1f
            topRightRow.visibility = View.VISIBLE
            handler.removeCallbacks(hidePrePlayChrome)
            handler.postDelayed(hidePrePlayChrome, delayMs)
        }
    }

    private fun hidePrePlayChromeNow() {
        handler.removeCallbacks(hidePrePlayChrome)
        topBackBtn.animate().cancel()
        topBackBtn.visibility = View.GONE
        topRightRow.animate().cancel()
        topRightRow.visibility = View.GONE
    }

    private fun showOsd() {
        if (!hasControllableVideo || webTouchPassthrough) {
            showPrePlayChrome(4000L)
            return
        }
        hidePrePlayChromeNow()
        osdOverlay.animate().cancel()
        osdOverlay.alpha = 1f
        osdOverlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsd)
        handler.postDelayed(hideOsd, 4200L)
    }

    private fun hideOsdNow() {
        handler.removeCallbacks(hideOsd)
        osdOverlay.animate().cancel()
        osdOverlay.visibility = View.GONE
    }

    private fun updateStateUi(playing: Boolean) {
        val srv = serverNames.getOrNull(serverIndex) ?: "STREAM"
        val label = when {
            isBuffering && playing -> "BUFFERING"
            playing -> "PLAYING"
            else -> "PAUSED"
        }
        osdStateText.text = "$label · ${speeds[speedIndex]}x · $srv"
        osdStateDot.background = UiStyle.roundedBox(
            this,
            if (playing) UiStyle.ACCENT_BRIGHT else UiStyle.MUTED,
            if (playing) UiStyle.ACCENT_BRIGHT else UiStyle.MUTED,
            99,
            0
        )
        osdPlayPauseIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun pollPlayerState() {
        val gen = loadGeneration
        webView.evaluateJavascript(AdBlockFilter.POLL_PLAYER_STATE_JS) { raw ->
            if (gen != loadGeneration) return@evaluateJavascript
            val jsonStr = decodeJsString(raw)
            if (jsonStr.isBlank()) return@evaluateJavascript
            val obj = try { JSONObject(jsonStr) } catch (_: Exception) { return@evaluateJavascript }
            if (!obj.optBoolean("found", false)) return@evaluateJavascript

            val playing = obj.optBoolean("playing", false)
            val buffering = obj.optBoolean("buffering", false)
            val stalledSec = obj.optInt("stalledSec", 0)
            val timeMs = obj.optLong("timeMs", 0L).coerceAtLeast(0L)
            val durMs = obj.optLong("durMs", 0L).coerceAtLeast(0L)

            isVideoPlaying = playing
            isBuffering = buffering && playing
            bufferingSpinner.visibility = if (hasControllableVideo && isBuffering) View.VISIBLE else View.GONE
            if (stalledSec >= 14 && !stallHintShown && hasControllableVideo) {
                stallHintShown = true
                if (serverNames.size > 1) {
                    showPill("Slow server — tap Server to switch")
                } else {
                    showPill("Buffering — connection is slow")
                }
            } else if (!isBuffering) {
                stallHintShown = false
            }

            if (!hasControllableVideo && (playing || timeMs > 0L)) {
                hasControllableVideo = true
                handler.removeCallbacks(autoStartRetry)
                webView.evaluateJavascript(AdBlockFilter.setPlaybackRateJs(speeds[speedIndex]), null)
                if (!webTouchPassthrough) {
                    webView.evaluateJavascript(AdBlockFilter.HIDE_WEB_CONTROLS_JS, null)
                    hidePrePlayChromeNow()
                    hideOsdNow()
                }
                if (pendingResumeSeek && resumePositionMs > 10_000L) {
                    val targetSec = resumePositionMs / 1000.0
                    pendingResumeSeek = false
                    webView.evaluateJavascript(
                        AdBlockFilter.seekToExactJs(targetSec, preservePlay = true),
                        null
                    )
                    showPill("Resumed at ${WatchHistoryStore.formatTime(resumePositionMs)}")
                } else {
                    showPill("$movieTitle · Playing")
                }
            }

            if (hasControllableVideo && !userSeeking) {
                currentPosMs = timeMs
                currentDurMs = durMs
                if (durMs > 0L) {
                    osdSeekBar.max = durMs.toInt()
                    osdSeekBar.progress = timeMs.toInt().coerceIn(0, durMs.toInt())
                    osdTimeView.text = "${fmtTime(timeMs)} / ${fmtTime(durMs)}"
                    if (autoNextOn &&
                        isSeries &&
                        episodeUrls.isNotEmpty() &&
                        episodeIndex < episodeUrls.lastIndex &&
                        !nextEpCancelled &&
                        !nextEpShowing &&
                        durMs > 60_000L &&
                        (durMs - timeMs) <= 12_000L
                    ) {
                        startNextEpisodeCountdown()
                    }
                } else {
                    osdTimeView.text = fmtTime(timeMs)
                }
                updateStateUi(playing)
            }

            val now = System.currentTimeMillis()
            if (rememberResumeOn && mediaLink.isNotBlank() && timeMs > 0L && now - lastSaveAt >= 5000L) {
                lastSaveAt = now
                resumePositionMs = timeMs
                WatchHistoryStore.updateProgress(this, mediaLink, timeMs, durMs)
            }
        }
    }

    private fun startNextEpisodeCountdown() {
        if (nextEpShowing || nextEpCancelled) return
        nextEpShowing = true
        nextEpCountdown = 5
        nextEpCard.visibility = View.VISIBLE
        nextEpCard.bringToFront()
        handler.removeCallbacks(nextEpTick)
        handler.post(nextEpTick)
    }

    private fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        val rate = speeds[speedIndex]
        webView.evaluateJavascript(AdBlockFilter.setPlaybackRateJs(rate), null)
        osdSpeedText.text = "${rate}x"
        updateStateUi(isVideoPlaying)
        hudOverlay.showCenterAction("Speed ${rate}x")
    }

    private fun toggleOrientation() {
        if (UiStyle.isTv(this)) return
        isLandscape = !isLandscape
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        applyImmersiveMode()
    }

    private fun showServerPickerDialog() {
        if (serverNames.size <= 1) {
            showPill("Only one server available")
            return
        }
        val items = serverNames.mapIndexed { idx, name ->
            if (idx == serverIndex) "$name ✓" else name
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Stream Server")
            .setItems(items) { _, which ->
                if (which != serverIndex) {
                    serverIndex = which
                    loadActiveServer()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun rebuildQuickBar() {
        quickBar.removeAllViews()
        fun addBtn(label: String, iconResId: Int? = null, accent: Boolean = false, onClick: () -> Unit) {
            val b = UiStyle.iconPillButton(
                this,
                iconResId,
                label,
                if (accent) UiStyle.ACCENT else UiStyle.SURFACE_2,
                if (accent) UiStyle.ACCENT else UiStyle.BORDER,
                if (accent) UiStyle.ACCENT_INK else UiStyle.INK,
                iconSizeDp = 14,
                radiusDp = 8,
                padH = 12,
                padV = 7,
                textSizeSp = 12f,
                mono = false
            ) {
                toggleQuickBar(false)
                onClick()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            }
            quickBar.addView(b)
        }

        addBtn("Back", R.drawable.ic_back) { finish() }

        if (episodeUrls.isNotEmpty()) {
            if (episodeIndex > 0) {
                addBtn("Prev Ep", R.drawable.ic_skip_prev) { switchEpisode(episodeIndex - 1) }
            }
            if (episodeIndex < episodeUrls.lastIndex) {
                addBtn("Next Ep", R.drawable.ic_skip_next, accent = true) { switchEpisode(episodeIndex + 1) }
            }
        }

        serverNames.forEachIndexed { idx, name ->
            addBtn(name, accent = idx == serverIndex) {
                serverIndex = idx
                loadActiveServer()
            }
        }

        addBtn("Quality", R.drawable.ic_sliders) { openQualitySelector() }

        addBtn("Web Fullscreen", R.drawable.ic_fullscreen) {
            webView.evaluateJavascript(AdBlockFilter.FORCE_FULLSCREEN_JS, null)
        }

        if (!UiStyle.isTv(this)) {
            addBtn("PiP", R.drawable.ic_pip) { enterPipMode() }
            addBtn("Rotate", R.drawable.ic_rotate) { toggleOrientation() }
        }

        addBtn(if (cursorMode) "Cursor: ON" else "Cursor: OFF") {
            cursorMode = !cursorMode
            if (!cursorMode) cursor.hideNow() else cursor.bumpVisibility()
            showPill(if (cursorMode) "TV Cursor ON" else "Touch / Scroll ON")
        }

        addBtn("Shield ($blockedCount)") {
            showPill("$blockedCount popups & trackers blocked")
        }

        addBtn("Reload", R.drawable.ic_restart) { loadActiveServer() }
        addBtn("Close", R.drawable.ic_close) { toggleQuickBar(false) }
    }

    private fun openQualitySelector() {
        webView.evaluateJavascript(AdBlockFilter.JW_GET_QUALITIES_JS) { raw ->
            val unquoted = decodeJsString(raw)
            if (unquoted.isBlank()) {
                showPill("Adaptive auto quality active")
                return@evaluateJavascript
            }

            try {
                val obj = JSONObject(unquoted)
                val levels = obj.optJSONArray("levels")
                val cur = obj.optInt("current", 0)
                if (levels == null || levels.length() == 0) {
                    showPill("Adaptive auto quality active")
                    return@evaluateJavascript
                }
                val labels = ArrayList<String>(levels.length())
                val indices = ArrayList<Int>(levels.length())
                for (i in 0 until levels.length()) {
                    val lv = levels.optJSONObject(i) ?: continue
                    val idx = lv.optInt("index", i)
                    val lbl = lv.optString("label", "Level $i")
                    labels.add(if (idx == cur) "$lbl ✓" else lbl)
                    indices.add(idx)
                }
                AlertDialog.Builder(this)
                    .setTitle("Video Quality")
                    .setItems(labels.toTypedArray()) { _, which ->
                        val chosenIdx = indices[which]
                        webView.evaluateJavascript(AdBlockFilter.jwSetQualityJs(chosenIdx), null)
                        showPill("Quality: ${labels[which].replace(" ✓", "")}")
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } catch (_: Exception) {
                showPill("Adaptive auto quality active")
            }
        }
    }

    private fun switchEpisode(targetIdx: Int) {
        if (targetIdx !in episodeUrls.indices) return
        val nextUrl = episodeUrls[targetIdx]
        val nextTitle = episodeTitles.getOrNull(targetIdx) ?: "Episode ${targetIdx + 1}"
        val nextNum = episodeNumbers.getOrNull(targetIdx) ?: (targetIdx + 1)

        // Immediately clear previous episode's paused/active OSD so WebView is unobstructed
        loadGeneration++
        handler.removeCallbacks(autoStartRetry)
        handler.removeCallbacks(nextEpTick)
        nextEpShowing = false
        nextEpCancelled = false
        nextEpCard.visibility = View.GONE
        hasControllableVideo = false
        isVideoPlaying = false
        webTouchPassthrough = false
        hideOsdNow()
        exitWebTouchChip.visibility = View.GONE
        showPrePlayChrome(4200L)
        webView.loadUrl("about:blank")

        showPill("Loading E$nextNum…")
        Lk21Client.executor.execute {
            val players = Lk21Client.fetchEpisodePlayers(nextUrl)
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (players.isEmpty()) {
                    Toast.makeText(this, "No servers found for $nextTitle", Toast.LENGTH_SHORT).show()
                    return@post
                }
                episodeIndex = targetIdx
                episodeNo = nextNum
                episodeTitle = nextTitle
                episodeUrl = nextUrl
                movieTitle = nextTitle
                resumePositionMs = 0L
                pendingResumeSeek = false
                serverNames = players.map { it.name }
                serverUrls = players.map { it.embedUrl }
                serverReferers = players.map { it.referer }
                serverIndex = serverIndex.coerceIn(0, serverUrls.lastIndex)
                DohNetwork.prefetchUrls(serverUrls)
                loadActiveServer()
            }
        }
    }

    private fun toggleQuickBar(show: Boolean) {
        if (show) {
            rebuildQuickBar()
            quickBarScroll.visibility = View.VISIBLE
            hidePrePlayChromeNow()
            cursor.hideNow()
            quickBar.getChildAt(0)?.requestFocus()
        } else {
            quickBarScroll.visibility = View.GONE
            applyImmersiveMode()
        }
    }

    private fun showPill(msg: String) {
        handler.post {
            pillView.text = msg
            pillView.alpha = 1f
            pillView.visibility = View.VISIBLE
            handler.removeCallbacks(hidePill)
            handler.postDelayed(hidePill, 2200L)
        }
    }

    private fun enterPipMode() {
        if (UiStyle.isTv(this)) return
        try {
            hideOsdNow()
            hidePrePlayChromeNow()
            nextEpCard.visibility = View.GONE
            hudOverlay.hideNow()
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Throwable) {
            hudOverlay.showCenterAction("PiP unavailable")
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            hideOsdNow()
            hidePrePlayChromeNow()
            nextEpCard.visibility = View.GONE
            hudOverlay.hideNow()
        } else {
            applyImmersiveMode()
            if (hasControllableVideo && !webTouchPassthrough) {
                showOsd()
            } else {
                showPrePlayChrome(3500L)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.userAgentString = DESKTOP_UA

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString() ?: return true
                val scheme = request.url?.scheme?.lowercase() ?: ""
                if (scheme != "http" && scheme != "https") {
                    blockedCount++
                    showPill("Blocked external link ($scheme)")
                    return true
                }
                if (blockAdHostsOn && AdBlockFilter.isBlockedAdHost(request.url?.host)) {
                    blockedCount++
                    showPill("Blocked ad redirect")
                    return true
                }
                if (strictShieldOn &&
                    request.isForMainFrame &&
                    !AdBlockFilter.isSameSite(allowedBaseDomain, url) &&
                    AdBlockFilter.baseDomain(url) != "videonode.de"
                ) {
                    blockedCount++
                    showPill("Blocked external redirect")
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (blockAdHostsOn && AdBlockFilter.isBlockedAdHost(request.url?.host)) {
                    blockedCount++
                    return AdBlockFilter.emptyResponse()
                }
                if (usingIframeWrapper && isEmbedHtmlCandidate(request)) {
                    fetchAndInjectBridge(request)?.let { return it }
                }
                if (DohNetwork.isWebProxyEnabled() && request.method.equals("GET", ignoreCase = true)) {
                    DohNetwork.proxyWebRequest(request, DESKTOP_UA)?.let { return it }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                val url = request.url?.toString() ?: ""
                val isPrimary = request.isForMainFrame ||
                    (allowedBaseDomain.isNotBlank() && AdBlockFilter.isSameSite(allowedBaseDomain, url))
                if (isPrimary && !hasControllableVideo) {
                    showPill("Connection issue — tap Controls to reload or switch server")
                    showPrePlayChrome(6000L)
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progressBar.visibility = View.VISIBLE
                view.evaluateJavascript(AdBlockFilter.ANTI_POPUP_JS, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progressBar.visibility = View.GONE
                view.evaluateJavascript(AdBlockFilter.ANTI_POPUP_JS, null)
                if (url.isNullOrBlank() || url == "about:blank") return
                if (hasControllableVideo && !webTouchPassthrough) {
                    view.evaluateJavascript(AdBlockFilter.HIDE_WEB_CONTROLS_JS, null)
                } else if (!hasControllableVideo && !webTouchPassthrough) {
                    handler.removeCallbacks(autoStartRetry)
                    autoStartAttempts = 0
                    handler.postDelayed(autoStartRetry, 450L)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                if (strictShieldOn) {
                    blockedCount++
                    showPill("Blocked popup ($blockedCount)")
                    return false
                }
                return super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                if (newProgress >= 100) progressBar.visibility = View.GONE
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                fullscreenContainer.visibility = View.VISIBLE
                webView.visibility = View.GONE
                osdOverlay.bringToFront()
                nextEpCard.bringToFront()
                topBackBtn.bringToFront()
                topRightRow.bringToFront()
                quickBarScroll.bringToFront()
                hudOverlay.bringToFront()
                cursor.hideNow()
                applyImmersiveMode()
            }

            override fun onHideCustomView() {
                exitCustomFullscreen()
            }
        }
    }

    private fun isEmbedHtmlCandidate(request: WebResourceRequest): Boolean {
        if (request.isForMainFrame) return false
        if (!request.method.equals("GET", ignoreCase = true)) return false
        val url = request.url?.toString() ?: return false
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val base = allowedBaseDomain
        if (base.isBlank() || !AdBlockFilter.isSameSite(base, url)) return false
        val accept = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
            ?.value ?: ""
        if (!accept.contains("text/html", ignoreCase = true)) return false
        val path = (request.url?.path ?: "").lowercase()
        if (path.contains("/api/") || path.contains("/assets/")) return false
        return true
    }

    private fun fetchAndInjectBridge(request: WebResourceRequest): WebResourceResponse? {
        val urlStr = request.url?.toString() ?: return null
        var conn: HttpURLConnection? = null
        return try {
            conn = DohNetwork.openConnection(urlStr).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 12_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", DESKTOP_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Encoding", "identity")
                request.requestHeaders?.forEach { (k, v) ->
                    if (k.equals("Referer", true) || k.equals("Accept-Language", true)) {
                        setRequestProperty(k, v)
                    }
                }
                val cookies = CookieManager.getInstance().getCookie(urlStr)
                if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
            }
            val code = conn.responseCode
            if (code != 200) return null
            val ct = conn.contentType ?: ""
            if (!ct.contains("text/html", ignoreCase = true)) return null

            val cm = CookieManager.getInstance()
            conn.headerFields?.forEach { (k, vals) ->
                if (k != null && k.equals("Set-Cookie", ignoreCase = true)) {
                    vals?.forEach { c -> if (!c.isNullOrBlank()) cm.setCookie(urlStr, c) }
                }
            }

            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val tag = "<script>${AdBlockFilter.IFRAME_BRIDGE_JS}</script>"
            val lower = html.lowercase()
            val bodyIdx = lower.lastIndexOf("</body>")
            val htmlIdx = lower.lastIndexOf("</html>")
            val injected = when {
                bodyIdx >= 0 -> html.substring(0, bodyIdx) + tag + html.substring(bodyIdx)
                htmlIdx >= 0 -> html.substring(0, htmlIdx) + tag + html.substring(htmlIdx)
                else -> html + tag
            }

            val respHeaders = LinkedHashMap<String, String>()
            conn.headerFields?.forEach { (k, vals) ->
                if (k == null || vals.isNullOrEmpty()) return@forEach
                val lk = k.lowercase()
                if (lk == "content-security-policy" ||
                    lk == "content-security-policy-report-only" ||
                    lk == "x-frame-options" ||
                    lk == "content-encoding" ||
                    lk == "content-length" ||
                    lk == "transfer-encoding" ||
                    lk == "set-cookie"
                ) return@forEach
                respHeaders[k] = vals.joinToString(", ")
            }

            val bytes = injected.toByteArray(Charsets.UTF_8)
            WebResourceResponse("text/html", "UTF-8", 200, "OK", respHeaders, ByteArrayInputStream(bytes))
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun exitCustomFullscreen() {
        val v = customView ?: return
        fullscreenContainer.removeView(v)
        fullscreenContainer.visibility = View.GONE
        webView.visibility = View.VISIBLE
        customView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        applyImmersiveMode()
    }

    private fun handleBackNavigation() {
        when {
            quickBarScroll.visibility == View.VISIBLE -> toggleQuickBar(false)
            webTouchPassthrough -> setWebTouchMode(false)
            customView != null -> exitCustomFullscreen()
            else -> finish()
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        handleBackNavigation()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        pillView.requestApplyInsets()
        topBackBtn.requestApplyInsets()
        topRightRow.requestApplyInsets()
        quickBarScroll.requestApplyInsets()
        osdOverlay.requestApplyInsets()
        applyImmersiveMode()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isInPictureInPictureMode) {
            applyImmersiveMode()
        }
    }

    private fun isPointInView(view: View, x: Float, y: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val r = Rect()
        view.getGlobalVisibleRect(r)
        return r.contains(x.toInt(), y.toInt())
    }

    private fun isTouchingOsdControl(ev: MotionEvent): Boolean {
        if (nextEpCard.visibility == View.VISIBLE && isPointInChild(nextEpCard, ev.rawX, ev.rawY)) return true
        if (quickBarScroll.visibility == View.VISIBLE) return true
        if (isPointInView(topBackBtn, ev.rawX, ev.rawY) || isPointInView(topRightRow, ev.rawX, ev.rawY)) return true
        if (osdOverlay.visibility != View.VISIBLE) return false
        return isPointInChild(osdTopBar, ev.rawX, ev.rawY) ||
            isPointInChild(osdCenterRow, ev.rawX, ev.rawY) ||
            isPointInChild(osdBottomBar, ev.rawX, ev.rawY)
    }

    private fun isPointInChild(view: View, x: Float, y: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val r = Rect()
        view.getGlobalVisibleRect(r)
        return r.contains(x.toInt(), y.toInt())
    }

    private fun cancelChildTouches(ev: MotionEvent) {
        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (UiStyle.isTv(this)) {
            return super.dispatchTouchEvent(ev)
        }

        if (isTouchingOsdControl(ev) && dragMode == 0) {
            return super.dispatchTouchEvent(ev)
        }

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.x
            downY = ev.y
            lastDragY = ev.y
            dragMode = 0
            doubleTapConsumed = false
            volumeAcc = 0f
        }

        val absorbVideoTouches = hasControllableVideo && !webTouchPassthrough

        gestureDetector.onTouchEvent(ev)
        if (doubleTapConsumed) {
            if (!absorbVideoTouches && ev.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelChildTouches(ev)
            }
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                doubleTapConsumed = false
            }
            return true
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (swipeGesturesOn) {
                    val dxTotal = ev.x - downX
                    val dyTotal = ev.y - downY
                    if (dragMode == 0 && abs(dyTotal) > touchSlop && abs(dyTotal) > abs(dxTotal) * 1.25f) {
                        dragMode = if (downX < root.width / 2f) 1 else 2
                        if (!absorbVideoTouches) cancelChildTouches(ev)
                        hudOverlay.cancelHide()
                    }
                    if (dragMode != 0) {
                        val h = root.height.toFloat().coerceAtLeast(300f)
                        val deltaY = lastDragY - ev.y
                        lastDragY = ev.y
                        if (dragMode == 1) adjustBrightness(deltaY / h) else adjustVolume(deltaY / h)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragMode != 0) {
                    dragMode = 0
                    return true
                }
            }
        }

        // In active OSD playback mode, consume raw video-surface touches so WebView never pauses on single tap.
        return if (absorbVideoTouches) true else super.dispatchTouchEvent(ev)
    }

    private fun adjustBrightness(fractionDelta: Float) {
        if (currentBrightness < 0f) {
            val lpB = window.attributes.screenBrightness
            currentBrightness = if (lpB in 0f..1f) lpB else {
                try {
                    Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                } catch (_: Exception) {
                    0.5f
                }
            }
        }
        currentBrightness = (currentBrightness + fractionDelta * 1.3f).coerceIn(0.05f, 1.0f)
        val lp = window.attributes
        lp.screenBrightness = currentBrightness
        window.attributes = lp
        hudOverlay.showBrightness((currentBrightness * 100).toInt())
    }

    private fun adjustVolume(fractionDelta: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        volumeAcc += fractionDelta * max * 1.3f
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (abs(volumeAcc) >= 1f) {
            val steps = volumeAcc.toInt()
            volumeAcc -= steps
            val next = (cur + steps).coerceIn(0, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
            hudOverlay.showVolume((next * 100) / max)
        } else {
            hudOverlay.showVolume((cur * 100) / max)
        }
    }

    private fun injectTap(x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        val targetView: View = if (customView != null) fullscreenContainer else webView
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0)
        targetView.dispatchTouchEvent(down)
        targetView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        if (quickBarScroll.visibility == View.VISIBLE) {
            if (event.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU)) {
                toggleQuickBar(false)
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_MENU) {
            toggleQuickBar(true)
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            when (code) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    showOsd()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    performSeekDelta(seekStepSec, showSide = true, isRight = true, accumSec = seekStepSec)
                    showOsd()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    performSeekDelta(-seekStepSec, showSide = true, isRight = false, accumSec = seekStepSec)
                    showOsd()
                    return true
                }
            }
        }

        if (hasControllableVideo && event.action == KeyEvent.ACTION_DOWN) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val step = if (event.repeatCount > 2) seekStepSec * 3 else seekStepSec
                    performSeekDelta(step, showSide = true, isRight = true, accumSec = step)
                    showOsd()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val step = if (event.repeatCount > 2) seekStepSec * 3 else seekStepSec
                    performSeekDelta(-step, showSide = true, isRight = false, accumSec = step)
                    showOsd()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (osdOverlay.visibility != View.VISIBLE) {
                        togglePlayPause()
                        showOsd()
                        return true
                    }
                }
            }
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) lastBackDown = SystemClock.uptimeMillis()
                else if (SystemClock.uptimeMillis() - lastBackDown > 500) {
                    toggleQuickBar(true)
                    return true
                }
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                if (SystemClock.uptimeMillis() - lastBackDown <= 500) {
                    handleBackNavigation()
                }
                return true
            }
        }

        if (!cursorMode && event.action == KeyEvent.ACTION_DOWN &&
            code in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            cursorMode = true
        }

        if (cursorMode && !hasControllableVideo) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (code == lastDpadKey) dpadRepeatCount++ else { lastDpadKey = code; dpadRepeatCount = 0 }
                val step = (20f + (dpadRepeatCount * 5f)).coerceAtMost(64f)
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        val (sx, sy) = cursor.moveBy(0f, -step)
                        if (sy != 0) webView.scrollBy(sx, sy)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val (sx, sy) = cursor.moveBy(0f, step)
                        if (sy != 0) webView.scrollBy(sx, sy)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val (sx, sy) = cursor.moveBy(-step, 0f)
                        if (sx != 0) webView.scrollBy(sx, sy)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val (sx, sy) = cursor.moveBy(step, 0f)
                        if (sx != 0) webView.scrollBy(sx, sy)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        cursor.bumpVisibility()
                        injectTap(cursor.cursorX, cursor.cursorY)
                        return true
                    }
                }
            } else if (event.action == KeyEvent.ACTION_UP && code == lastDpadKey) {
                dpadRepeatCount = 0
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun saveWatchRecord(posMs: Long, durMs: Long) {
        if (!rememberResumeOn || mediaLink.isBlank()) return
        WatchHistoryStore.save(
            this,
            WatchRecord(
                mediaLink = mediaLink,
                title = mediaTitle.ifBlank { movieTitle },
                thumbnail = mediaThumb,
                isSeries = isSeries,
                positionMs = posMs,
                durationMs = durMs,
                season = seasonKey,
                episodeNo = episodeNo,
                episodeTitle = episodeTitle,
                episodeUrl = episodeUrl,
                serverIndex = serverIndex,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun fmtTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return ""
        return try {
            JSONObject("{\"v\":$raw}").optString("v")
        } catch (_: Exception) {
            ""
        }
    }

    override fun onPause() {
        if (rememberResumeOn && mediaLink.isNotBlank() && currentPosMs > 0L) {
            WatchHistoryStore.updateProgress(this, mediaLink, currentPosMs, currentDurMs)
        }
        if (!isInPictureInPictureMode) {
            handler.removeCallbacks(statePoll)
            handler.removeCallbacks(autoStartRetry)
            try {
                webView.onPause()
                webView.pauseTimers()
            } catch (_: Exception) {}
        }
        super.onPause()
    }

    override fun onStop() {
        if (rememberResumeOn && mediaLink.isNotBlank() && currentPosMs > 0L) {
            WatchHistoryStore.updateProgress(this, mediaLink, currentPosMs, currentDurMs)
            TvChannelsHelper.syncWatchNextInBackground(this)
        }
        handler.removeCallbacks(statePoll)
        handler.removeCallbacks(autoStartRetry)
        try {
            webView.onPause()
            webView.pauseTimers()
        } catch (_: Exception) {}
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        try {
            webView.resumeTimers()
            webView.onResume()
        } catch (_: Exception) {}
        handler.removeCallbacks(statePoll)
        handler.post(statePoll)
        applyImmersiveMode()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        hudOverlay.hideNow()
        try { webView.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}
