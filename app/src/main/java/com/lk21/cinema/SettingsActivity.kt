package com.lk21.cinema

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var cacheValueView: TextView
    private var checkingUpdate = false
    private var activeDownload: AppUpdater.DownloadHandle? = null
    private var pendingInstallFile: java.io.File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (::cacheValueView.isInitialized) {
            cacheValueView.text = formatBytes(PosterLoader.cacheSizeBytes(this))
        }
        val pending = pendingInstallFile
        if (pending != null && pending.isFile && packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = null
            try {
                AppUpdater.installApk(this, pending)
            } catch (e: Exception) {
                Toast.makeText(this, "Install failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        activeDownload?.cancel()
        activeDownload = null
        super.onDestroy()
    }

    private fun dp(v: Int): Int = UiStyle.dp(this, v)

    private fun buildUi() {
        val isTv = UiStyle.isTv(this)
        val padH = if (isTv) dp(32) else dp(16)
        val padV = if (isTv) dp(24) else dp(12)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(UiStyle.BG))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, dp(32))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
        }
        val backBtn = UiStyle.circleIconButton(
            this,
            R.drawable.ic_back,
            fillHex = UiStyle.SURFACE,
            strokeHex = UiStyle.BORDER,
            tintHex = UiStyle.INK,
            sizeDp = 36,
            iconSizeDp = 18
        ) { finish() }.apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(12)
        }
        val titleView = TextView(this).apply {
            text = "Settings"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = UiStyle.fontDisplayBold(this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val verName = AppUpdater.currentVersion(this)
        val verPill = TextView(this).apply {
            text = "Mirunema v$verName"
            setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiStyle.fontMono(this@SettingsActivity, bold = true)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = UiStyle.roundedBox(this@SettingsActivity, UiStyle.SURFACE, UiStyle.BORDER, 99, 1)
        }
        header.addView(backBtn)
        header.addView(titleView)
        header.addView(verPill)
        root.addView(header)

        // 1. Playback & Player
        addSection(root, "PLAYBACK & PLAYER") { box ->
            val servers = arrayOf("CAST", "P2P", "HYDRAX")
            addValueRow(box, "Preferred Stream Server", null, AppSettings.preferredServer(this), false) { v ->
                val cur = AppSettings.preferredServer(this)
                showChoiceDialog("Preferred Stream Server", servers, servers.indexOf(cur).coerceAtLeast(0)) { chosen ->
                    AppSettings.setPreferredServer(this, chosen)
                    v.text = chosen
                }
            }
            addDivider(box)

            val speedVals = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            val speedLabels = arrayOf("0.75x", "1.0x", "1.25x", "1.5x", "2.0x")
            val curSpeed = AppSettings.defaultSpeed(this)
            val curSpeedIdx = speedVals.indices.minByOrNull { kotlin.math.abs(speedVals[it] - curSpeed) } ?: 1
            addValueRow(box, "Default Playback Speed", null, speedLabels[curSpeedIdx], false) { v ->
                val idxNow = speedVals.indices.minByOrNull { kotlin.math.abs(speedVals[it] - AppSettings.defaultSpeed(this)) } ?: 1
                showChoiceDialog("Default Playback Speed", speedLabels, idxNow) { chosen ->
                    val i = speedLabels.indexOf(chosen).coerceAtLeast(1)
                    AppSettings.setDefaultSpeed(this, speedVals[i])
                    v.text = chosen
                }
            }
            addDivider(box)

            addToggleRow(
                box,
                "Auto-Landscape on Play",
                "Launch player directly in fullscreen",
                AppSettings.autoLandscapeOnPlay(this)
            ) { AppSettings.setAutoLandscapeOnPlay(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Auto-Next Episode Countdown",
                "5s prompt before playing next episode",
                AppSettings.autoNextEpisode(this)
            ) { AppSettings.setAutoNextEpisode(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Remember Resume Position",
                "Save timestamp locally on pause or exit",
                AppSettings.rememberResumePosition(this)
            ) { AppSettings.setRememberResumePosition(this, it) }
        }

        // 2. Controls & Gestures
        addSection(root, "CONTROLS & GESTURES") { box ->
            addToggleRow(
                box,
                "Fullscreen Swipe Gestures",
                "Brightness (Left) & Volume (Right)",
                AppSettings.swipeGesturesEnabled(this)
            ) { AppSettings.setSwipeGesturesEnabled(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Double-Tap Center to Pause",
                "Prevent accidental single-tap pauses",
                AppSettings.doubleTapCenterPause(this)
            ) { AppSettings.setDoubleTapCenterPause(this, it) }
            addDivider(box)

            val steps = intArrayOf(5, 10, 15, 30)
            val stepLabels = arrayOf("5 sec", "10 sec", "15 sec", "30 sec")
            val curStep = AppSettings.seekStepSeconds(this)
            val stepIdx = steps.indexOf(curStep).let { if (it >= 0) it else 1 }
            addValueRow(box, "Seek Step Duration", null, stepLabels[stepIdx], false) { v ->
                val cur = AppSettings.seekStepSeconds(this)
                val idxNow = steps.indexOf(cur).let { if (it >= 0) it else 1 }
                showChoiceDialog("Seek Step Duration", stepLabels, idxNow) { chosen ->
                    val i = stepLabels.indexOf(chosen).coerceAtLeast(1)
                    AppSettings.setSeekStepSeconds(this, steps[i])
                    v.text = chosen
                }
            }
        }

        // 3. Privacy & Ad Shield
        addSection(root, "PRIVACY & AD SHIELD") { box ->
            addToggleRow(
                box,
                "Strict Popup & Redirect Shield",
                "Zero external links or browser exits",
                AppSettings.strictPopupShield(this)
            ) { AppSettings.setStrictPopupShield(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Block Ad & Tracker Domains",
                "45+ ad and betting hosts blocked in-app",
                AppSettings.blockAdHosts(this)
            ) { AppSettings.setBlockAdHosts(this, it) }
        }

        // 3b. Network & DNS
        addSection(root, "NETWORK & DNS") { box ->
            val dohKeys = arrayOf(
                DohNetwork.PROVIDER_CLOUDFLARE,
                DohNetwork.PROVIDER_GOOGLE,
                DohNetwork.PROVIDER_OFF
            )
            val dohLabels = arrayOf("Cloudflare (1.1.1.1)", "Google (8.8.8.8)", "Off (System DNS)")
            val curDohIdx = dohKeys.indexOf(AppSettings.dohProvider(this)).coerceAtLeast(0)
            addValueRow(
                box,
                "DNS-over-HTTPS (DoH)",
                "Bypass ISP DNS blocks and speed up lookups",
                dohLabels[curDohIdx],
                false
            ) { v ->
                val idxNow = dohKeys.indexOf(AppSettings.dohProvider(this)).coerceAtLeast(0)
                showChoiceDialog("DNS-over-HTTPS (DoH)", dohLabels, idxNow) { chosen ->
                    val i = dohLabels.indexOf(chosen).coerceAtLeast(0)
                    val key = dohKeys[i]
                    AppSettings.setDohProvider(this, key)
                    DohNetwork.configure(key, AppSettings.dohProxyWebStreams(this))
                    Lk21Client.clearCache()
                    v.text = chosen
                    Toast.makeText(this, "DNS set to $chosen", Toast.LENGTH_SHORT).show()
                }
            }
            addDivider(box)

            addToggleRow(
                box,
                "Route Video Streams via DoH",
                "Use DoH for player embeds & video segments",
                AppSettings.dohProxyWebStreams(this)
            ) { enabled ->
                AppSettings.setDohProxyWebStreams(this, enabled)
                DohNetwork.configure(AppSettings.dohProvider(this), enabled)
            }
        }

        // 4. Discovery & Features
        addSection(root, "DISCOVERY & FEATURES") { box ->
            addToggleRow(
                box,
                "Live Search Recommendations",
                "Instant poster matches while typing",
                AppSettings.liveSearchSuggestions(this)
            ) { AppSettings.setLiveSearchSuggestions(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Continue Watching Strip",
                "Show resume rail on Home screen",
                AppSettings.showContinueWatching(this)
            ) { AppSettings.setShowContinueWatching(this, it) }
            addDivider(box)

            addToggleRow(
                box,
                "Save Search History",
                "Store recent queries on device",
                AppSettings.saveSearchHistory(this)
            ) { AppSettings.setSaveSearchHistory(this, it) }
        }

        // 5. Storage & About
        addSection(root, "STORAGE & ABOUT") { box ->
            cacheValueView = addValueRow(
                box,
                "Clear Poster & Network Cache",
                null,
                formatBytes(PosterLoader.cacheSizeBytes(this)),
                false
            ) { v ->
                PosterLoader.clearCache(this)
                Lk21Client.clearCache()
                v.text = "0 B"
                Toast.makeText(this, "Poster and network cache cleared", Toast.LENGTH_SHORT).show()
            }
            addDivider(box)

            addValueRow(box, "Reset Watch & Search History", null, "Clear", true) { _ ->
                AlertDialog.Builder(this)
                    .setTitle("Reset History")
                    .setMessage("Clear all Watch History and Search History from this device?")
                    .setPositiveButton("Clear") { _, _ ->
                        WatchHistoryStore.clear(this)
                        SearchHistoryStore.clear(this)
                        Toast.makeText(this, "Watch and search history cleared", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            addDivider(box)

            addValueRow(
                box,
                "Check for Updates",
                "Download & install latest release in-app",
                "v$verName",
                true
            ) { v ->
                if (!checkingUpdate) {
                    runUpdateCheck(v)
                }
            }
            addDivider(box)

            addValueRow(box, "About & Documentation", "Gestures guide, engine specs & credits", "v$verName", true) {
                startActivity(Intent(this, AboutActivity::class.java))
            }
        }

        // Footnote
        val footnote = TextView(this).apply {
            text = "Mirunema v$verName"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(UiStyle.INK_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiStyle.fontMono(this@SettingsActivity)
            setPadding(0, dp(10), 0, dp(8))
        }
        root.addView(footnote)

        scroll.addView(root)
        setContentView(scroll)
        UiStyle.applySafeInsets(this, root, padH, padV, padH, dp(32))
    }

    private fun addSection(parent: LinearLayout, heading: String, populate: (LinearLayout) -> Unit) {
        val hdr = TextView(this).apply {
            text = heading
            setTextColor(Color.parseColor(UiStyle.ACCENT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = UiStyle.fontMono(this@SettingsActivity, bold = true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
                bottomMargin = dp(6)
            }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            UiStyle.clipRounded(this, 14)
            background = UiStyle.roundedBox(this@SettingsActivity, UiStyle.SURFACE, UiStyle.BORDER, 14, 1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        populate(card)
        parent.addView(hdr)
        parent.addView(card)
    }

    private fun addDivider(box: LinearLayout) {
        box.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(UiStyle.BORDER))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
        })
    }

    private fun addToggleRow(
        box: LinearLayout,
        title: String,
        subtitle: String,
        initial: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        var checked = initial
        val row = makeInteractiveRow()
        val txtCol = makeTextCol(title, subtitle)

        val switchTrack = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(24))
        }
        val knob = View(this).apply {
            background = UiStyle.roundedBox(this@SettingsActivity, UiStyle.CTA_WHITE, UiStyle.CTA_WHITE, 99, 0)
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL).apply {
                marginStart = dp(2)
            }
        }
        switchTrack.addView(knob)

        fun renderSwitch(animate: Boolean) {
            switchTrack.background = UiStyle.roundedBox(
                this,
                if (checked) UiStyle.ACCENT else "#27272D",
                if (checked) UiStyle.ACCENT else UiStyle.BORDER,
                99,
                1
            )
            val tx = if (checked) dp(20).toFloat() else 0f
            if (animate) {
                knob.animate().translationX(tx).setDuration(140L).start()
            } else {
                knob.translationX = tx
            }
        }
        renderSwitch(animate = false)

        row.setOnClickListener {
            checked = !checked
            renderSwitch(animate = true)
            onToggle(checked)
        }

        row.addView(txtCol)
        row.addView(switchTrack)
        box.addView(row)
    }

    private fun addValueRow(
        box: LinearLayout,
        title: String,
        subtitle: String?,
        valueText: String,
        crimsonValue: Boolean,
        onClick: (TextView) -> Unit
    ): TextView {
        val row = makeInteractiveRow()
        val txtCol = makeTextCol(title, subtitle)
        val valView = TextView(this).apply {
            text = valueText
            setTextColor(Color.parseColor(if (crimsonValue) UiStyle.ACCENT_BRIGHT else UiStyle.INK_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiStyle.fontMono(this@SettingsActivity, bold = crimsonValue)
            setPadding(dp(8), 0, dp(4), 0)
        }
        val chev = UiStyle.iconView(
            this,
            R.drawable.ic_chevron_right,
            15,
            if (crimsonValue) UiStyle.ACCENT_BRIGHT else UiStyle.MUTED
        )
        row.setOnClickListener { onClick(valView) }
        row.addView(txtCol)
        row.addView(valView)
        row.addView(chev)
        box.addView(row)
        return valView
    }

    private fun makeInteractiveRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnFocusChangeListener { v, hasFocus ->
                v.setBackgroundColor(if (hasFocus) Color.parseColor(UiStyle.SURFACE_2) else Color.TRANSPARENT)
            }
        }
    }

    private fun makeTextCol(title: String, subtitle: String?): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = UiStyle.fontBody(this@SettingsActivity, 600)
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(this@SettingsActivity).apply {
                    text = subtitle
                    setTextColor(Color.parseColor(UiStyle.MUTED))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = UiStyle.fontBody(this@SettingsActivity)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
            }
        }
    }

    private fun runUpdateCheck(statusView: TextView) {
        val currentVer = AppUpdater.currentVersion(this)
        checkingUpdate = true
        statusView.text = "Checking..."
        AppUpdater.checkForUpdate(this) { result ->
            if (isFinishing || isDestroyed) return@checkForUpdate
            checkingUpdate = false
            result.onSuccess { info ->
                if (info.isNewer) {
                    statusView.text = "v${info.version}"
                    showUpdateAvailableDialog(info, statusView)
                } else {
                    statusView.text = "Up to date"
                    Toast.makeText(this, "Mirunema v$currentVer is up to date", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                statusView.text = "v$currentVer"
                Toast.makeText(
                    this,
                    err.message ?: "Failed to check for updates",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showUpdateAvailableDialog(info: AppUpdater.ReleaseInfo, statusView: TextView) {
        val sizeText = if (info.sizeBytes > 0L) " (${formatBytes(info.sizeBytes)})" else ""
        val notes = info.notes.ifBlank { "New release available." }
        AlertDialog.Builder(this)
            .setTitle("Update available: v${info.version}$sizeText")
            .setMessage(notes)
            .setPositiveButton("Download & Install") { _, _ ->
                startInAppDownload(info, statusView)
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun startInAppDownload(info: AppUpdater.ReleaseInfo, statusView: TextView) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        val msgView = TextView(this).apply {
            text = "Preparing download..."
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = UiStyle.fontBody(this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        wrap.addView(msgView)
        wrap.addView(bar)

        val dlg = AlertDialog.Builder(this)
            .setTitle("Downloading v${info.version}")
            .setView(wrap)
            .setCancelable(false)
            .setNegativeButton("Cancel") { d, _ ->
                activeDownload?.cancel()
                activeDownload = null
                d.dismiss()
            }
            .show()

        statusView.text = "Downloading..."
        activeDownload = AppUpdater.downloadApk(
            this,
            info,
            onProgress = { dl, total ->
                if (isFinishing || isDestroyed) return@downloadApk
                if (total > 0L) {
                    bar.isIndeterminate = false
                    val pct = ((dl * 100L) / total).toInt().coerceIn(0, 100)
                    bar.progress = pct
                    msgView.text = "${formatBytes(dl)} / ${formatBytes(total)} ($pct%)"
                } else {
                    bar.isIndeterminate = true
                    msgView.text = "Downloaded ${formatBytes(dl)}"
                }
            },
            onComplete = { res ->
                activeDownload = null
                if (isFinishing || isDestroyed) return@downloadApk
                if (dlg.isShowing) dlg.dismiss()
                res.onSuccess { file ->
                    statusView.text = "Install v${info.version}"
                    try {
                        val started = AppUpdater.installApk(this, file)
                        if (!started) {
                            pendingInstallFile = file
                            Toast.makeText(
                                this,
                                "Allow installs from Mirunema to continue",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: Exception) {
                        Toast.makeText(this, "Install failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    statusView.text = "v${info.version}"
                    val msg = if (err is InterruptedException) "Download cancelled"
                    else (err.message ?: "Download failed")
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun showChoiceDialog(
        title: String,
        options: Array<String>,
        checkedIndex: Int,
        onChosen: (String) -> Unit
    ) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options, checkedIndex) { dialog, which ->
                onChosen(options[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
            else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
