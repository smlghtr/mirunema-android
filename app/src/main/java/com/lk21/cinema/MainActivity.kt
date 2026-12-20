package com.lk21.cinema

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private enum class Tab { FEATURED, MOVIES, SERIES, ANIME, GENRES, YEARS, REGION, WATCHLIST, HISTORY, SEARCH }

    private data class NavState(
        val tab: Tab,
        val page: Int,
        val query: String,
        val subMode: String,
        val filterUrl: String,
        val filterName: String
    )

    private val handler = Handler(Looper.getMainLooper())
    private var activeTab = Tab.FEATURED
    private var currentPage = 1
    private var currentQuery = ""
    private var subMode = "latest"
    private var filterUrl = ""
    private var filterName = ""

    private var genres = emptyList<GenreItem>()
    private var years = emptyList<GenreItem>()
    private var countries = emptyList<GenreItem>()
    private var movies = emptyList<MovieItem>()
    private var gridCols = 2
    private var requestToken = 0
    private var suggestToken = 0
    private var suggestRunnable: Runnable? = null
    private var suppressSearchWatcher = false
    private var lastRootBackMs = 0L
    private var searchExpandedMobile = false
    private val navStack = ArrayList<NavState>()

    private lateinit var outerRoot: LinearLayout
    private lateinit var contentColumn: LinearLayout
    private lateinit var searchWrap: LinearLayout
    private lateinit var searchLeadIcon: ImageView
    private lateinit var searchInput: EditText
    private lateinit var clearSearchBtn: FrameLayout
    private lateinit var searchSuggestScroll: ScrollView
    private lateinit var searchSuggestBox: LinearLayout
    private lateinit var tabRow: LinearLayout
    private lateinit var filterStripScroll: HorizontalScrollView
    private lateinit var filterStrip: LinearLayout

    private lateinit var feedList: ListView
    private lateinit var feedHeader: LinearLayout
    private lateinit var heroCard: FrameLayout
    private lateinit var heroPoster: ImageView
    private lateinit var heroTitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroPlayBtn: LinearLayout
    private lateinit var heroListBtn: LinearLayout
    private lateinit var heroListIcon: ImageView
    private lateinit var heroListText: TextView
    private lateinit var heroInfoBtn: FrameLayout
    private lateinit var continueWrap: LinearLayout
    private lateinit var continueStrip: LinearLayout
    private lateinit var sectionTitle: TextView
    private lateinit var sectionMeta: TextView
    private lateinit var adapter: GridRowAdapter

    private lateinit var loaderView: ProgressBar
    private lateinit var stateBox: LinearLayout
    private lateinit var stateMsg: TextView
    private lateinit var retryBtn: LinearLayout
    private lateinit var pagerBar: LinearLayout
    private lateinit var prevBtn: LinearLayout
    private lateinit var nextBtn: LinearLayout
    private lateinit var pageLabel: TextView

    private lateinit var bottomNavWrap: LinearLayout
    private val bottomNavItems = mutableMapOf<String, Triple<ImageView, TextView, View>>()

    private val tabButtons = mutableMapOf<Tab, Button>()
    private var heroItem: MovieItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DohNetwork.init(this)
        DohNetwork.prefetchHosts(
            listOf("tv13.lk21official.cc", "tv1.nontondrama.vip", "animasu.love", "v21.animasu.dog", "videonode.de")
        )
        PosterLoader.init(this)
        buildUi()
        updateGridColumns()
        loadCurrentTab()
    }

    override fun onResume() {
        super.onResume()
        renderHeroBillboard()
        renderContinueWatching()
        if (activeTab == Tab.HISTORY || activeTab == Tab.WATCHLIST) {
            loadCurrentTab()
        }
        updateBottomNavStyles()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        contentColumn.requestApplyInsets()
        if (::bottomNavWrap.isInitialized) bottomNavWrap.requestApplyInsets()
        updateGridColumns()
        adapter.notifyDataSetChanged()
    }

    private fun dp(v: Int): Int = UiStyle.dp(this, v)

    private fun buildUi() {
        val isTv = UiStyle.isTv(this)
        val wide = isTv || resources.configuration.screenWidthDp >= 640
        val padH = if (isTv) dp(28) else dp(14)
        val padV = if (isTv) dp(18) else dp(8)

        outerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(UiStyle.BG))
        }

        contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(padH, padV, padH, if (wide) padV else 0)
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val logoMark = UiStyle.createMirunemaLogoTile(this, 30, darkTile = true).apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(10)
        }

        val brandText = TextView(this).apply {
            text = "MIRUNEMA"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f)
            typeface = UiStyle.fontDisplayBold(this@MainActivity)
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        brandRow.addView(logoMark)
        brandRow.addView(brandText)

        if (isTv) {
            val tvSettingsBtn = UiStyle.iconPillButton(
                this,
                R.drawable.ic_settings,
                "Settings",
                UiStyle.SURFACE,
                UiStyle.BORDER,
                UiStyle.INK,
                iconSizeDp = 15,
                padH = 12,
                padV = 6,
                textSizeSp = 12f
            ) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            }
            val tvAboutBtn = UiStyle.iconPillButton(
                this,
                R.drawable.ic_info,
                "About",
                UiStyle.SURFACE,
                UiStyle.BORDER,
                UiStyle.INK_2,
                iconSizeDp = 15,
                padH = 12,
                padV = 6,
                textSizeSp = 12f
            ) {
                startActivity(Intent(this, AboutActivity::class.java))
            }
            brandRow.addView(tvSettingsBtn)
            brandRow.addView(tvAboutBtn)
        } else {
            val mobileSearchBtn = UiStyle.circleIconButton(
                this,
                R.drawable.ic_search,
                fillHex = UiStyle.SURFACE,
                strokeHex = UiStyle.BORDER,
                tintHex = UiStyle.INK,
                sizeDp = 34,
                iconSizeDp = 17
            ) { openMobileSearchBar() }
            brandRow.addView(mobileSearchBtn)
        }

        // Search input box
        searchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(6), dp(4))
            background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 11, 1)
            visibility = if (wide) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        searchLeadIcon = UiStyle.iconView(this, R.drawable.ic_search, 17, UiStyle.MUTED).apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(8)
        }

        searchInput = EditText(this).apply {
            hint = "Search movies, series, anime…"
            setHintTextColor(Color.parseColor(UiStyle.MUTED))
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = UiStyle.fontBody(this@MainActivity, 500)
            background = null
            isSingleLine = true
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(2), dp(7), dp(4), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, event ->
                val isMobileEnter = !UiStyle.isTv(this@MainActivity) &&
                    event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    isMobileEnter
                ) {
                    runSearch()
                    true
                } else false
            }
            setOnKeyListener { _, keyCode, event ->
                if (UiStyle.isTv(this@MainActivity) &&
                    event.action == KeyEvent.ACTION_UP &&
                    (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                ) {
                    showSearchKeyboard()
                    true
                } else false
            }
            setOnFocusChangeListener { _, hasFocus ->
                searchWrap.background = UiStyle.roundedBox(
                    this@MainActivity,
                    UiStyle.SURFACE,
                    if (hasFocus) UiStyle.ACCENT else UiStyle.BORDER,
                    11,
                    1
                )
                searchLeadIcon.setColorFilter(Color.parseColor(if (hasFocus) UiStyle.ACCENT else UiStyle.MUTED))
                if (hasFocus) {
                    onSearchQueryChanged(text?.toString() ?: "")
                }
            }
            setOnClickListener {
                showSearchKeyboard()
                onSearchQueryChanged(text?.toString() ?: "")
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppressSearchWatcher) return
                    val q = s?.toString() ?: ""
                    clearSearchBtn.visibility = if (q.trim().isNotEmpty()) View.VISIBLE else View.GONE
                    if (hasFocus() || q.trim().isNotEmpty()) {
                        onSearchQueryChanged(q)
                    }
                }
            })
        }

        clearSearchBtn = UiStyle.circleIconButton(
            this,
            R.drawable.ic_close,
            fillHex = UiStyle.SURFACE_2,
            strokeHex = UiStyle.SURFACE_2,
            tintHex = UiStyle.INK_2,
            sizeDp = 24,
            iconSizeDp = 13
        ) {
            suppressSearchWatcher = true
            searchInput.setText("")
            suppressSearchWatcher = false
            clearSearchBtn.visibility = View.GONE
            hideSearchSuggestions()
            if (activeTab == Tab.SEARCH) {
                navigateTo(Tab.FEATURED, 1, "", "latest", "", "", pushHistory = true)
            }
        }.apply {
            visibility = View.GONE
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(6)
        }

        val goBtn = UiStyle.iconPillButton(
            this,
            iconResId = null,
            label = "Find",
            fillHex = UiStyle.ACCENT,
            strokeHex = UiStyle.ACCENT,
            fgHex = UiStyle.ACCENT_INK,
            radiusDp = 8,
            padH = 12,
            padV = 6,
            textSizeSp = 12f
        ) { runSearch() }

        searchWrap.addView(searchLeadIcon)
        searchWrap.addView(searchInput)
        searchWrap.addView(clearSearchBtn)
        searchWrap.addView(goBtn)

        topBar.addView(brandRow)
        topBar.addView(searchWrap)

        // Live Search Recommendations
        searchSuggestScroll = ScrollView(this).apply {
            visibility = View.GONE
            background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 14, 1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        searchSuggestBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        searchSuggestScroll.addView(searchSuggestBox)

        // Category Tabs
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tabEntries = listOf(
            Tab.FEATURED to "All",
            Tab.MOVIES to "Movies",
            Tab.SERIES to "Series",
            Tab.ANIME to "Anime",
            Tab.GENRES to "Genres",
            Tab.YEARS to "Years",
            Tab.REGION to "Region",
            Tab.WATCHLIST to "My List",
            Tab.HISTORY to "History"
        )
        tabEntries.forEach { (tab, label) ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                isFocusable = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = UiStyle.fontBody(this@MainActivity, 600)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                minimumHeight = 0
                minHeight = 0
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnFocusChangeListener { _, _ -> updateTabStyles() }
                setOnClickListener { selectTab(tab) }
            }
            tabButtons[tab] = btn
            tabRow.addView(btn)
        }
        tabScroll.addView(tabRow)

        // Filter / Sub-menu Chip Strip
        filterStripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        filterStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filterStripScroll.addView(filterStrip)

        // Build Feed Header
        feedHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        buildHeroBillboard()
        buildContinueWatchingSection()

        val sectionHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(8)
            }
        }
        sectionTitle = TextView(this).apply {
            text = "Trending Now"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            typeface = UiStyle.fontDisplayBold(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        sectionMeta = TextView(this).apply {
            text = "Loading…"
            setTextColor(Color.parseColor(UiStyle.MUTED))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = UiStyle.fontMono(this@MainActivity)
        }
        sectionHead.addView(sectionTitle)
        sectionHead.addView(sectionMeta)

        feedHeader.addView(heroCard)
        feedHeader.addView(continueWrap)
        feedHeader.addView(sectionHead)

        // Subtle Footer
        val feedFooter = TextView(this).apply {
            text = "Mirunema v2.0"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(UiStyle.MUTED))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = UiStyle.fontMono(this@MainActivity)
            setPadding(0, dp(14), 0, dp(14))
            layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        adapter = GridRowAdapter()
        feedList = ListView(this).apply {
            divider = null
            dividerHeight = 0
            selector = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
            itemsCanFocus = true
            isFocusable = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(6))
            addHeaderView(feedHeader, null, false)
            addFooterView(feedFooter, null, false)
            this.adapter = this@MainActivity.adapter
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        loaderView = ProgressBar(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)
        }

        stateBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        stateMsg = TextView(this).apply {
            setTextColor(Color.parseColor(UiStyle.MUTED))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = UiStyle.fontBody(this@MainActivity)
            gravity = Gravity.CENTER
        }
        retryBtn = UiStyle.iconPillButton(
            this,
            R.drawable.ic_restart,
            "Retry",
            UiStyle.ACCENT,
            UiStyle.ACCENT,
            UiStyle.ACCENT_INK,
            iconSizeDp = 15,
            padH = 16,
            padV = 8
        ) { loadCurrentTab() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        stateBox.addView(stateMsg)
        stateBox.addView(retryBtn)

        contentFrame.addView(feedList)
        contentFrame.addView(loaderView)
        contentFrame.addView(stateBox)

        // Pagination Bar with native chevron SVGs
        pagerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, dp(4))
        }
        prevBtn = UiStyle.iconPillButton(
            this,
            R.drawable.ic_chevron_left,
            "Prev",
            UiStyle.SURFACE,
            UiStyle.BORDER,
            UiStyle.INK,
            iconSizeDp = 14,
            padH = 12,
            padV = 6,
            textSizeSp = 12f
        ) {
            if (currentPage > 1) {
                navigateTo(activeTab, currentPage - 1, currentQuery, subMode, filterUrl, filterName, pushHistory = true)
            }
        }
        pageLabel = TextView(this).apply {
            text = "Page 1"
            setTextColor(Color.parseColor(UiStyle.MUTED))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = UiStyle.fontMono(this@MainActivity)
            setPadding(dp(16), 0, dp(16), 0)
        }
        nextBtn = UiStyle.iconPillButton(
            this,
            R.drawable.ic_chevron_right,
            "Next",
            UiStyle.SURFACE,
            UiStyle.BORDER,
            UiStyle.INK,
            iconSizeDp = 14,
            padH = 12,
            padV = 6,
            textSizeSp = 12f
        ) {
            navigateTo(activeTab, currentPage + 1, currentQuery, subMode, filterUrl, filterName, pushHistory = true)
        }
        pagerBar.addView(prevBtn)
        pagerBar.addView(pageLabel)
        pagerBar.addView(nextBtn)

        contentColumn.addView(topBar)
        contentColumn.addView(searchSuggestScroll)
        contentColumn.addView(tabScroll)
        contentColumn.addView(filterStripScroll)
        contentColumn.addView(contentFrame)
        contentColumn.addView(pagerBar)

        outerRoot.addView(contentColumn)

        if (!isTv) {
            buildBottomNav()
            outerRoot.addView(bottomNavWrap)
        }

        setContentView(outerRoot)
        applyTopAndBottomSafeInsets(padH, padV, isTv, wide)
        updateTabStyles()
        updateBottomNavStyles()
        renderHeroBillboard()
        renderContinueWatching()
    }

    private fun buildHeroBillboard() {
        val heroH = if (UiStyle.isTv(this)) dp(265) else dp(328)
        heroCard = FrameLayout(this).apply {
            visibility = View.GONE
            background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 18, 1)
            UiStyle.clipRounded(this, 18)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heroH
            ).apply { bottomMargin = dp(14) }
        }

        heroPoster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val gradView = View(this).apply {
            background = UiStyle.verticalGradient("#000A0A0B", "#B80A0A0B", "#FA0A0A0B")
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val featTag = TextView(this).apply {
            text = "FEATURED"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = UiStyle.fontMono(this@MainActivity, bold = true)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = UiStyle.roundedBox(this@MainActivity, "#D90A0A0B", "#88E50914", 6, 1)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(14), dp(14), 0, 0) }
        }

        val overlayCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        heroTitle = TextView(this).apply {
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = UiStyle.fontDisplayBold(this@MainActivity)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        heroMeta = TextView(this).apply {
            setTextColor(Color.parseColor(UiStyle.INK_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = UiStyle.fontMono(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(12)
            }
        }

        val ctaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        heroPlayBtn = UiStyle.iconPillButton(
            this,
            R.drawable.ic_play,
            "Play",
            UiStyle.CTA_WHITE,
            UiStyle.CTA_WHITE,
            UiStyle.CTA_WHITE_INK,
            iconSizeDp = 16,
            radiusDp = 9,
            padH = 18,
            padV = 10,
            textSizeSp = 14f
        ) {
            heroItem?.let { openDetail(it) }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.25f).apply { marginEnd = dp(8) }
        }

        heroListBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = UiStyle.roundedBox(this@MainActivity, "#E01E1E22", UiStyle.BORDER, 9, 1)
            UiStyle.attachPressScale(this)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.05f).apply { marginEnd = dp(8) }
            setOnFocusChangeListener { _, hasFocus ->
                background = UiStyle.roundedBox(
                    this@MainActivity,
                    "#E01E1E22",
                    if (hasFocus) UiStyle.ACCENT else UiStyle.BORDER,
                    9,
                    if (hasFocus) 2 else 1
                )
            }
            setOnClickListener {
                heroItem?.let { item ->
                    val added = FavoritesStore.toggle(this@MainActivity, item)
                    updateHeroListBtn(item)
                    Toast.makeText(
                        this@MainActivity,
                        if (added) "Added to My List" else "Removed from My List",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (activeTab == Tab.WATCHLIST) loadCurrentTab()
                }
            }
        }
        heroListIcon = UiStyle.iconView(this, R.drawable.ic_plus, 16, UiStyle.INK).apply {
            (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(6)
        }
        heroListText = TextView(this).apply {
            text = "My List"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = UiStyle.fontBody(this@MainActivity, 600)
            isSingleLine = true
        }
        heroListBtn.addView(heroListIcon)
        heroListBtn.addView(heroListText)

        heroInfoBtn = FrameLayout(this).apply {
            isFocusable = true
            isClickable = true
            background = UiStyle.roundedBox(this@MainActivity, "#E01E1E22", UiStyle.BORDER, 9, 1)
            UiStyle.attachPressScale(this)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            addView(UiStyle.iconView(this@MainActivity, R.drawable.ic_info, 18, UiStyle.INK_2).apply {
                layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            })
            setOnClickListener { heroItem?.let { openDetail(it) } }
        }

        ctaRow.addView(heroPlayBtn)
        ctaRow.addView(heroListBtn)
        ctaRow.addView(heroInfoBtn)

        overlayCol.addView(heroTitle)
        overlayCol.addView(heroMeta)
        overlayCol.addView(ctaRow)

        heroCard.addView(heroPoster)
        heroCard.addView(gradView)
        heroCard.addView(featTag)
        heroCard.addView(overlayCol)
    }

    private fun buildContinueWatchingSection() {
        continueWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val cwHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val cwLabel = TextView(this).apply {
            text = "Continue Watching"
            setTextColor(Color.parseColor(UiStyle.INK))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = UiStyle.fontDisplayBold(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val seeAll = TextView(this).apply {
            text = "See all"
            setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = UiStyle.fontBody(this@MainActivity, 600)
            setPadding(dp(6), dp(2), dp(2), dp(2))
            setOnClickListener { selectTab(Tab.HISTORY) }
        }
        cwHeader.addView(cwLabel)
        cwHeader.addView(seeAll)

        val cwScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        continueStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cwScroll.addView(continueStrip)
        continueWrap.addView(cwHeader)
        continueWrap.addView(cwScroll)
    }

    private fun buildBottomNav() {
        bottomNavWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(UiStyle.RAIL))
        }
        val topBorder = View(this).apply {
            setBackgroundColor(Color.parseColor(UiStyle.BORDER))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(60)
            )
        }

        val items = listOf(
            "Home" to R.drawable.ic_home,
            "Search" to R.drawable.ic_search,
            "Watchlist" to R.drawable.ic_bookmark,
            "Settings" to R.drawable.ic_settings
        )
        items.forEach { (key, iconRes) ->
            val tabBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true
                isClickable = true
                UiStyle.attachPressScale(this)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    when (key) {
                        "Home" -> navigateTo(Tab.FEATURED, 1, "", "latest", "", "", pushHistory = true)
                        "Search" -> openMobileSearchBar()
                        "Watchlist" -> selectTab(Tab.WATCHLIST)
                        "Settings" -> startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }
                }
            }
            val activeBar = View(this).apply {
                setBackgroundColor(Color.parseColor(UiStyle.ACCENT))
                visibility = View.INVISIBLE
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(2))
            }
            val icon = UiStyle.iconView(this, iconRes, 20, UiStyle.MUTED).apply {
                (layoutParams as ViewGroup.MarginLayoutParams).apply {
                    topMargin = dp(9)
                    bottomMargin = dp(4)
                }
            }
            val lblView = TextView(this).apply {
                text = key
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = UiStyle.fontBody(this@MainActivity, 600)
                isSingleLine = true
            }
            tabBox.addView(activeBar)
            tabBox.addView(icon)
            tabBox.addView(lblView)
            bottomNavItems[key] = Triple(icon, lblView, activeBar)
            row.addView(tabBox)
        }

        bottomNavWrap.addView(topBorder)
        bottomNavWrap.addView(row)
    }

    private fun updateBottomNavStyles() {
        if (!::bottomNavWrap.isInitialized) return
        val activeKey = when {
            activeTab == Tab.WATCHLIST -> "Watchlist"
            activeTab == Tab.SEARCH || searchExpandedMobile -> "Search"
            else -> "Home"
        }
        bottomNavItems.forEach { (key, triple) ->
            val isAct = key == activeKey
            val (ico, lbl, bar) = triple
            val colorHex = if (isAct) UiStyle.ACCENT else UiStyle.MUTED
            if (key == "Watchlist") {
                ico.setImageResource(if (isAct) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark)
            }
            ico.setColorFilter(Color.parseColor(colorHex))
            lbl.setTextColor(Color.parseColor(colorHex))
            lbl.typeface = UiStyle.fontBody(this, if (isAct) 700 else 500)
            bar.visibility = if (isAct) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun showSearchKeyboard() {
        searchInput.requestFocus()
        val len = searchInput.text?.length ?: 0
        searchInput.setSelection(len)
        searchInput.post {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@post
            if (!imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)) {
                @Suppress("DEPRECATION")
                imm.showSoftInput(searchInput, InputMethodManager.SHOW_FORCED)
            }
        }
    }

    private fun openMobileSearchBar() {
        searchExpandedMobile = true
        searchWrap.visibility = View.VISIBLE
        showSearchKeyboard()
        onSearchQueryChanged(searchInput.text?.toString() ?: "")
        updateBottomNavStyles()
    }

    private fun applyTopAndBottomSafeInsets(padH: Int, padV: Int, isTv: Boolean, wide: Boolean) {
        UiStyle.applySystemBarStyle(this)
        contentColumn.setOnApplyWindowInsetsListener { v, insets ->
            val safe = readInsets(insets)
            v.setPadding(
                padH + safe[0],
                padV + safe[1],
                padH + safe[2],
                if (wide) (padV + safe[3]) else 0
            )
            insets
        }
        if (::bottomNavWrap.isInitialized && !isTv) {
            bottomNavWrap.setOnApplyWindowInsetsListener { v, insets ->
                val safe = readInsets(insets)
                v.setPadding(safe[0], 0, safe[2], safe[3])
                insets
            }
            bottomNavWrap.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { v.requestApplyInsets() }
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
        contentColumn.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.requestApplyInsets() }
            override fun onViewDetachedFromWindow(v: View) {}
        })
    }

    @Suppress("DEPRECATION")
    private fun readInsets(insets: WindowInsets): IntArray {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val ins = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                intArrayOf(ins.left, ins.top, ins.right, ins.bottom)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cutout = insets.displayCutout
                intArrayOf(
                    maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                    maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                    maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                    maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
                )
            } else {
                intArrayOf(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
        } catch (_: Throwable) {
            intArrayOf(0, 0, 0, 0)
        }
    }

    private fun updateGridColumns() {
        val wDp = resources.configuration.screenWidthDp
        gridCols = when {
            wDp >= 1150 -> 6
            wDp >= 860 -> 5
            wDp >= 640 -> 4
            wDp >= 440 -> 3
            else -> 2
        }
    }

    private fun updateTabStyles() {
        tabButtons.forEach { (tab, btn) ->
            val selected = tab == activeTab
            val focused = btn.hasFocus()
            val fill = when {
                selected -> UiStyle.ACCENT
                focused -> UiStyle.SURFACE_2
                else -> UiStyle.SURFACE
            }
            val stroke = if (focused) UiStyle.INK else if (selected) UiStyle.ACCENT else UiStyle.BORDER
            val fg = if (selected) UiStyle.ACCENT_INK else if (focused) UiStyle.INK else UiStyle.INK_2
            btn.background = UiStyle.roundedBox(this, fill, stroke, 99, if (focused) 2 else 1)
            btn.setTextColor(Color.parseColor(fg))
        }
    }

    private fun currentNavState() = NavState(activeTab, currentPage, currentQuery, subMode, filterUrl, filterName)

    private fun navigateTo(
        tab: Tab,
        page: Int,
        query: String,
        newSubMode: String,
        newFilterUrl: String,
        newFilterName: String,
        pushHistory: Boolean
    ) {
        val target = NavState(tab, page, query, newSubMode, newFilterUrl, newFilterName)
        val curr = currentNavState()
        if (curr == target) return
        if (pushHistory) {
            if (navStack.size >= 30) navStack.removeAt(0)
            navStack.add(curr)
        }
        activeTab = tab
        currentPage = page
        currentQuery = query
        subMode = newSubMode
        filterUrl = newFilterUrl
        filterName = newFilterName

        if (tab == Tab.SEARCH) {
            suppressSearchWatcher = true
            searchInput.setText(query)
            suppressSearchWatcher = false
            clearSearchBtn.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
        } else {
            clearSearchBtn.visibility = if (searchInput.text.isNullOrBlank()) View.GONE else View.VISIBLE
            if (!UiStyle.isTv(this) && resources.configuration.screenWidthDp < 640 && tab != Tab.FEATURED) {
                searchExpandedMobile = false
                searchWrap.visibility = View.GONE
            }
        }
        hideSearchSuggestions()
        updateTabStyles()
        updateBottomNavStyles()
        updateFilterStripVisibility()
        loadCurrentTab()
    }

    private fun selectTab(tab: Tab) {
        val defaultFilter = when (tab) {
            Tab.GENRES -> genres.firstOrNull()?.let { it.url to it.name } ?: ("" to "")
            Tab.YEARS -> years.firstOrNull()?.let { it.url to it.name } ?: ("" to "")
            Tab.REGION -> countries.firstOrNull()?.let { it.url to it.name } ?: ("" to "")
            else -> "" to ""
        }
        navigateTo(tab, 1, currentQuery, "latest", defaultFilter.first, defaultFilter.second, pushHistory = true)
    }

    private fun runSearch() {
        val q = searchInput.text.toString().trim()
        if (q.isEmpty()) return
        if (AppSettings.saveSearchHistory(this)) {
            SearchHistoryStore.add(this, q)
        }
        hideSearchSuggestions()
        clearSearchBtn.visibility = View.VISIBLE
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        navigateTo(Tab.SEARCH, 1, q, subMode, "", "", pushHistory = true)
    }

    private fun hideSearchSuggestions() {
        suggestRunnable?.let { handler.removeCallbacks(it) }
        suggestToken++
        searchSuggestScroll.visibility = View.GONE
    }

    private fun onSearchQueryChanged(raw: String) {
        val q = raw.trim()
        suggestRunnable?.let { handler.removeCallbacks(it) }
        val myToken = ++suggestToken

        val recent = if (AppSettings.saveSearchHistory(this)) SearchHistoryStore.list(this) else emptyList()
        if (q.isEmpty()) {
            renderSuggestionsPanel("", recent, emptyList())
            return
        }

        val matchingRecent = recent.filter { it.contains(q, ignoreCase = true) }
        if (!AppSettings.liveSearchSuggestions(this) || q.length < 2) {
            renderSuggestionsPanel(q, matchingRecent, emptyList())
            return
        }

        renderSuggestionsPanel(q, matchingRecent, emptyList(), loading = true)
        val r = Runnable {
            Lk21Client.executor.execute {
                val results = try {
                    Lk21Client.searchAll(q, 1).take(7)
                } catch (_: Throwable) {
                    emptyList()
                }
                handler.post {
                    if (myToken != suggestToken) return@post
                    renderSuggestionsPanel(q, matchingRecent, results, loading = false)
                }
            }
        }
        suggestRunnable = r
        handler.postDelayed(r, 280L)
    }

    private fun renderSuggestionsPanel(
        query: String,
        recentQueries: List<String>,
        liveResults: List<MovieItem>,
        loading: Boolean = false
    ) {
        searchSuggestBox.removeAllViews()
        if (recentQueries.isEmpty() && liveResults.isEmpty() && query.isEmpty()) {
            searchSuggestScroll.visibility = View.GONE
            return
        }

        val topHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val hdrTitle = TextView(this).apply {
            text = if (query.isEmpty()) "RECENT SEARCHES" else "LIVE RECOMMENDATIONS"
            setTextColor(Color.parseColor(if (query.isEmpty()) UiStyle.MUTED else UiStyle.ACCENT_BRIGHT))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = UiStyle.fontMono(this@MainActivity, bold = true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeSug = UiStyle.iconPillButton(
            this, null, "Hide", UiStyle.SURFACE_2, UiStyle.BORDER, UiStyle.INK_2,
            padH = 10, padV = 4, textSizeSp = 11f
        ) { hideSearchSuggestions() }
        topHeader.addView(hdrTitle)
        if (query.isEmpty() && recentQueries.isNotEmpty()) {
            val clearAll = UiStyle.iconPillButton(
                this, null, "Clear", UiStyle.SURFACE_2, UiStyle.BORDER, UiStyle.ACCENT_BRIGHT,
                padH = 10, padV = 4, textSizeSp = 11f
            ) {
                SearchHistoryStore.clear(this)
                hideSearchSuggestions()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            }
            topHeader.addView(clearAll)
        }
        topHeader.addView(closeSug)
        searchSuggestBox.addView(topHeader)

        if (recentQueries.isNotEmpty()) {
            val chipScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            recentQueries.take(8).forEach { rq ->
                val chip = makeFilterChip(rq, false) {
                    suppressSearchWatcher = true
                    searchInput.setText(rq)
                    searchInput.setSelection(rq.length)
                    suppressSearchWatcher = false
                    runSearch()
                }
                chip.setOnLongClickListener {
                    SearchHistoryStore.remove(this, rq)
                    onSearchQueryChanged(query)
                    true
                }
                chipRow.addView(chip)
            }
            chipScroll.addView(chipRow)
            searchSuggestBox.addView(chipScroll)
        }

        if (loading && liveResults.isEmpty()) {
            val loadingTxt = TextView(this).apply {
                text = "Searching \"$query\"…"
                setTextColor(Color.parseColor(UiStyle.MUTED))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = UiStyle.fontMono(this@MainActivity)
                setPadding(dp(2), dp(4), dp(2), dp(6))
            }
            searchSuggestBox.addView(loadingTxt)
        }

        for (item in liveResults) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE_2, UiStyle.BORDER, 9, 1)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnFocusChangeListener { _, hasFocus ->
                    background = UiStyle.roundedBox(
                        this@MainActivity,
                        if (hasFocus) UiStyle.SURFACE_FOCUS else UiStyle.SURFACE_2,
                        if (hasFocus) UiStyle.ACCENT else UiStyle.BORDER,
                        9,
                        if (hasFocus) 2 else 1
                    )
                }
                setOnClickListener {
                    if (AppSettings.saveSearchHistory(this@MainActivity)) {
                        SearchHistoryStore.add(this@MainActivity, query)
                    }
                    hideSearchSuggestions()
                    (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(searchInput.windowToken, 0)
                    openDetail(item)
                }
            }
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 6, 0)
                UiStyle.clipRounded(this, 6)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(50)).apply { marginEnd = dp(10) }
            }
            PosterLoader.load(item.thumbnail, thumb)
            val txtCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tView = TextView(this).apply {
                text = item.title
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = UiStyle.fontBody(this@MainActivity, 600)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val isAni = AnimasuClient.isAnimasuUrl(item.link)
            val sub = listOfNotNull(
                if (isAni) "ANIME" else if (item.isSeries) "SERIES" else "MOVIE",
                item.year,
                item.rating,
                item.quality
            ).joinToString(" · ")
            val sView = TextView(this).apply {
                text = sub
                setTextColor(Color.parseColor(if (isAni || item.isSeries) UiStyle.ACCENT_BRIGHT else UiStyle.INK_2))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = UiStyle.fontMono(this@MainActivity)
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            txtCol.addView(tView)
            txtCol.addView(sView)

            val chev = UiStyle.iconView(this, R.drawable.ic_chevron_right, 15, UiStyle.MUTED).apply {
                (layoutParams as ViewGroup.MarginLayoutParams).marginStart = dp(6)
            }
            row.addView(thumb)
            row.addView(txtCol)
            row.addView(chev)
            searchSuggestBox.addView(row)
        }

        if (query.isNotEmpty()) {
            val allBtn = UiStyle.iconPillButton(
                this,
                R.drawable.ic_chevron_right,
                "See all results for \"$query\"",
                UiStyle.ACCENT_TINT,
                UiStyle.ACCENT,
                UiStyle.ACCENT_BRIGHT,
                iconSizeDp = 15,
                radiusDp = 9,
                padH = 12,
                padV = 9,
                textSizeSp = 12.5f
            ) { runSearch() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            searchSuggestBox.addView(allBtn)
        }

        val lp = searchSuggestScroll.layoutParams
        lp.height = if (liveResults.size >= 3) dp(260) else ViewGroup.LayoutParams.WRAP_CONTENT
        searchSuggestScroll.layoutParams = lp
        searchSuggestScroll.visibility = View.VISIBLE
    }

    private fun updateFilterStripVisibility() {
        when (activeTab) {
            Tab.MOVIES, Tab.SERIES -> {
                filterStripScroll.visibility = View.VISIBLE
                renderTypeChips(includeOngoing = false)
            }
            Tab.ANIME -> {
                filterStripScroll.visibility = View.VISIBLE
                renderTypeChips(includeOngoing = true)
            }
            Tab.GENRES -> {
                filterStripScroll.visibility = View.VISIBLE
                if (genres.isNotEmpty()) renderOptionChips(genres)
            }
            Tab.YEARS -> {
                filterStripScroll.visibility = View.VISIBLE
                if (years.isNotEmpty()) renderOptionChips(years)
            }
            Tab.REGION -> {
                filterStripScroll.visibility = View.VISIBLE
                if (countries.isNotEmpty()) renderOptionChips(countries)
            }
            else -> filterStripScroll.visibility = View.GONE
        }
    }

    private fun renderTypeChips(includeOngoing: Boolean = false) {
        filterStrip.removeAllViews()
        val modes = if (includeOngoing) {
            listOf("latest" to "Latest", "popular" to "Popular", "ongoing" to "Ongoing")
        } else {
            listOf("latest" to "Latest", "popular" to "Popular")
        }
        modes.forEach { (mode, label) ->
            val selected = subMode == mode
            val btn = makeFilterChip(label, selected) {
                navigateTo(activeTab, 1, currentQuery, mode, "", "", pushHistory = true)
            }
            filterStrip.addView(btn)
        }
    }

    private fun renderOptionChips(options: List<GenreItem>) {
        filterStrip.removeAllViews()
        options.forEachIndexed { idx, opt ->
            val selected = (filterUrl == opt.url) || (filterUrl.isEmpty() && idx == 0)
            val btn = makeFilterChip(opt.name, selected) {
                navigateTo(activeTab, 1, currentQuery, subMode, opt.url, opt.name, pushHistory = true)
            }
            filterStrip.addView(btn)
        }
    }

    private fun makeFilterChip(label: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            isFocusable = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = UiStyle.fontBody(this@MainActivity, 600)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            minimumHeight = 0
            minHeight = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
            setTextColor(Color.parseColor(if (selected) UiStyle.ACCENT_BRIGHT else UiStyle.INK_2))
            background = UiStyle.roundedBox(
                this@MainActivity,
                if (selected) UiStyle.ACCENT_TINT else UiStyle.SURFACE,
                if (selected) UiStyle.ACCENT else UiStyle.BORDER,
                99,
                1
            )
            setOnFocusChangeListener { _, hasFocus ->
                background = UiStyle.roundedBox(
                    this@MainActivity,
                    if (selected) UiStyle.ACCENT_TINT else UiStyle.SURFACE,
                    if (hasFocus) UiStyle.ACCENT else if (selected) UiStyle.ACCENT else UiStyle.BORDER,
                    99,
                    if (hasFocus) 2 else 1
                )
            }
            setOnClickListener { onClick() }
        }
    }

    private fun loadCurrentTab() {
        val token = ++requestToken
        loaderView.visibility = View.VISIBLE
        stateBox.visibility = View.GONE
        sectionMeta.text = "Loading…"
        updateFilterStripVisibility()

        sectionTitle.text = when (activeTab) {
            Tab.FEATURED -> "Trending Now"
            Tab.MOVIES -> if (subMode == "popular") "Popular Movies" else "Latest Movies"
            Tab.SERIES -> if (subMode == "popular") "Popular Series" else "Latest Series"
            Tab.ANIME -> when (subMode) {
                "popular" -> "Popular Anime"
                "ongoing" -> "Ongoing Anime"
                else -> "Latest Anime"
            }
            Tab.SEARCH -> "Search: \"$currentQuery\""
            Tab.GENRES -> if (filterName.isNotEmpty()) "Genre: $filterName" else "Genres"
            Tab.YEARS -> if (filterName.isNotEmpty()) "Year: $filterName" else "Years"
            Tab.REGION -> if (filterName.isNotEmpty()) "Region: $filterName" else "Region"
            Tab.WATCHLIST -> "My List"
            Tab.HISTORY -> "Watch History"
        }

        renderHeroBillboard()
        renderContinueWatching()

        if (activeTab == Tab.HISTORY || activeTab == Tab.WATCHLIST) {
            loaderView.visibility = View.GONE
            val list = if (activeTab == Tab.WATCHLIST) FavoritesStore.list(this) else historyAsMovies()
            movies = list
            adapter.notifyDataSetChanged()
            feedList.setSelection(0)
            sectionMeta.text = if (activeTab == Tab.WATCHLIST) "${list.size} saved" else "${list.size} watched"
            pagerBar.visibility = View.GONE
            if (list.isEmpty()) {
                stateMsg.text = if (activeTab == Tab.WATCHLIST) {
                    "My List is empty. Open any title and tap My List."
                } else {
                    "No watch history yet. Play a movie or series to resume here."
                }
                retryBtn.visibility = View.GONE
                stateBox.visibility = View.VISIBLE
            } else {
                stateBox.visibility = View.GONE
            }
            return
        }

        Lk21Client.executor.execute {
            val items = try {
                if (activeTab == Tab.GENRES && genres.isEmpty()) {
                    val loaded = Lk21Client.fetchGenres()
                    handler.post {
                        if (token != requestToken) return@post
                        genres = loaded
                        if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                            filterUrl = loaded[0].url
                            filterName = loaded[0].name
                        }
                        renderOptionChips(genres)
                    }
                    if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                        filterUrl = loaded[0].url
                        filterName = loaded[0].name
                    }
                } else if (activeTab == Tab.YEARS && years.isEmpty()) {
                    val loaded = Lk21Client.fetchYears()
                    handler.post {
                        if (token != requestToken) return@post
                        years = loaded
                        if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                            filterUrl = loaded[0].url
                            filterName = loaded[0].name
                        }
                        renderOptionChips(years)
                    }
                    if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                        filterUrl = loaded[0].url
                        filterName = loaded[0].name
                    }
                } else if (activeTab == Tab.REGION && countries.isEmpty()) {
                    val loaded = Lk21Client.fetchCountries()
                    handler.post {
                        if (token != requestToken) return@post
                        countries = loaded
                        if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                            filterUrl = loaded[0].url
                            filterName = loaded[0].name
                        }
                        renderOptionChips(countries)
                    }
                    if (filterUrl.isEmpty() && loaded.isNotEmpty()) {
                        filterUrl = loaded[0].url
                        filterName = loaded[0].name
                    }
                }

                when (activeTab) {
                    Tab.FEATURED -> Lk21Client.fetchFeatured()
                    Tab.MOVIES -> if (subMode == "popular") Lk21Client.fetchPopular(currentPage) else Lk21Client.fetchLatest(currentPage)
                    Tab.SERIES -> if (subMode == "popular") Lk21Client.fetchSeriesPopular(currentPage) else Lk21Client.fetchSeriesLatest(currentPage)
                    Tab.ANIME -> when (subMode) {
                        "popular" -> AnimasuClient.fetchPopular(currentPage)
                        "ongoing" -> AnimasuClient.fetchOngoing()
                        else -> AnimasuClient.fetchLatest(currentPage)
                    }
                    Tab.SEARCH -> Lk21Client.searchAll(currentQuery, currentPage)
                    Tab.GENRES, Tab.YEARS, Tab.REGION ->
                        if (filterUrl.isNotEmpty()) Lk21Client.fetchByPath(filterUrl, currentPage) else emptyList()
                    Tab.WATCHLIST -> FavoritesStore.list(this@MainActivity)
                    Tab.HISTORY -> historyAsMovies()
                }
            } catch (_: Throwable) {
                emptyList()
            }

            handler.post {
                if (token != requestToken) return@post
                loaderView.visibility = View.GONE
                movies = items
                renderHeroBillboard()
                renderContinueWatching()
                adapter.notifyDataSetChanged()
                feedList.setSelection(0)
                sectionMeta.text = "${items.size} titles"

                if (filterName.isNotEmpty()) {
                    when (activeTab) {
                        Tab.GENRES -> sectionTitle.text = "Genre: $filterName"
                        Tab.YEARS -> sectionTitle.text = "Year: $filterName"
                        Tab.REGION -> sectionTitle.text = "Region: $filterName"
                        else -> {}
                    }
                }

                if (items.isEmpty()) {
                    stateMsg.text = if (activeTab == Tab.SEARCH) "No results for \"$currentQuery\"." else "No titles found for this filter."
                    retryBtn.visibility = if (activeTab == Tab.SEARCH) View.GONE else View.VISIBLE
                    stateBox.visibility = View.VISIBLE
                } else {
                    stateBox.visibility = View.GONE
                    if (activeTab == Tab.FEATURED) {
                        TvChannelsHelper.syncInBackground(this, featuredSeed = items)
                    }
                }

                val isFilterTab = activeTab in setOf(Tab.GENRES, Tab.YEARS, Tab.REGION)
                val showPager = activeTab != Tab.FEATURED &&
                    activeTab != Tab.HISTORY &&
                    activeTab != Tab.WATCHLIST &&
                    !(activeTab == Tab.ANIME && subMode == "ongoing") &&
                    (!isFilterTab || filterUrl.isNotEmpty())
                pagerBar.visibility = if (showPager) View.VISIBLE else View.GONE
                if (showPager) {
                    prevBtn.isEnabled = currentPage > 1
                    prevBtn.alpha = if (currentPage > 1) 1f else 0.4f
                    nextBtn.isEnabled = items.isNotEmpty()
                    nextBtn.alpha = if (items.isNotEmpty()) 1f else 0.4f
                    pageLabel.text = "Page $currentPage"
                }
            }
        }
    }

    private fun renderHeroBillboard() {
        val lead = if (activeTab == Tab.FEATURED) movies.firstOrNull() else null
        heroItem = lead
        if (lead == null) {
            heroCard.visibility = View.GONE
            return
        }
        heroCard.visibility = View.VISIBLE
        heroTitle.text = lead.title
        heroMeta.text = listOfNotNull(
            lead.year,
            lead.rating?.let { "Rating $it" },
            lead.quality,
            if (lead.isSeries) "SERIES" else null
        ).joinToString("  ·  ").ifEmpty { "Stream In-App · Mirunema" }
        PosterLoader.load(lead.thumbnail, heroPoster)
        updateHeroListBtn(lead)
    }

    private fun updateHeroListBtn(item: MovieItem) {
        val saved = FavoritesStore.isFavorite(this, item.link)
        heroListIcon.setImageResource(if (saved) R.drawable.ic_check else R.drawable.ic_plus)
        val fg = if (saved) UiStyle.ACCENT_BRIGHT else UiStyle.INK
        heroListIcon.setColorFilter(Color.parseColor(fg))
        heroListText.setTextColor(Color.parseColor(fg))
        heroListText.text = if (saved) "In My List" else "My List"
    }

    private fun historyAsMovies(): List<MovieItem> {
        return WatchHistoryStore.list(this).map { r ->
            val progressLabel = when {
                r.isSeries && r.episodeNo > 0 && r.positionMs > 10_000L ->
                    "S${r.season.ifBlank { "1" }} E${r.episodeNo} · ${WatchHistoryStore.formatTime(r.positionMs)}"
                r.isSeries && r.episodeNo > 0 ->
                    "S${r.season.ifBlank { "1" }} E${r.episodeNo}"
                r.positionMs > 10_000L && r.durationMs > 0L ->
                    "${WatchHistoryStore.formatTime(r.positionMs)} / ${WatchHistoryStore.formatTime(r.durationMs)}"
                r.positionMs > 10_000L ->
                    "Resume ${WatchHistoryStore.formatTime(r.positionMs)}"
                else -> "Watched"
            }
            MovieItem(
                title = r.title,
                link = r.mediaLink,
                thumbnail = r.thumbnail.takeIf { it.isNotBlank() },
                rating = null,
                year = null,
                quality = null,
                duration = progressLabel,
                isSeries = r.isSeries
            )
        }
    }

    private fun renderContinueWatching() {
        if (activeTab != Tab.FEATURED || !AppSettings.showContinueWatching(this)) {
            continueWrap.visibility = View.GONE
            return
        }
        val records = WatchHistoryStore.list(this).take(10)
        if (records.isEmpty()) {
            continueWrap.visibility = View.GONE
            return
        }
        continueWrap.visibility = View.VISIBLE
        continueStrip.removeAllViews()
        for (r in records) {
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 10, 1)
                UiStyle.clipRounded(this, 10)
                UiStyle.attachPressScale(this)
                layoutParams = LinearLayout.LayoutParams(dp(114), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
                setOnFocusChangeListener { _, hasFocus ->
                    background = UiStyle.roundedBox(
                        this@MainActivity,
                        if (hasFocus) UiStyle.SURFACE_FOCUS else UiStyle.SURFACE,
                        if (hasFocus) UiStyle.ACCENT else UiStyle.BORDER,
                        10,
                        if (hasFocus) 2 else 1
                    )
                }
                setOnClickListener {
                    openDetail(
                        MovieItem(
                            title = r.title,
                            link = r.mediaLink,
                            thumbnail = r.thumbnail.takeIf { it.isNotBlank() },
                            rating = null,
                            year = null,
                            quality = null,
                            duration = null,
                            isSeries = r.isSeries
                        )
                    )
                }
                setOnLongClickListener {
                    confirmRemoveHistory(r.mediaLink, r.title)
                    true
                }
            }

            val posterWrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(146))
            }
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.parseColor(UiStyle.SURFACE_2))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            PosterLoader.load(r.thumbnail.takeIf { it.isNotBlank() }, thumb)

            val cwScrim = View(this).apply {
                background = UiStyle.verticalGradient("#000A0A0B", "#000A0A0B", "#E60A0A0B")
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(70),
                    Gravity.BOTTOM
                )
            }

            val playCircle = FrameLayout(this).apply {
                background = UiStyle.roundedBox(this@MainActivity, "#CC0A0A0B", UiStyle.CTA_WHITE, 99, 1)
                layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
                addView(UiStyle.iconView(this@MainActivity, R.drawable.ic_play, 14, UiStyle.CTA_WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER).apply {
                        marginStart = dp(1)
                    }
                })
            }

            val ratio = if (r.durationMs > 0L && r.positionMs > 0L) {
                (r.positionMs.toFloat() / r.durationMs.toFloat()).coerceIn(0.08f, 0.96f)
            } else 0.35f
            val progTrack = FrameLayout(this).apply {
                setBackgroundColor(Color.parseColor(UiStyle.BORDER))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM)
            }
            val progFill = View(this).apply {
                setBackgroundColor(Color.parseColor(UiStyle.ACCENT))
                layoutParams = FrameLayout.LayoutParams((dp(114) * ratio).toInt().coerceAtLeast(dp(8)), dp(4))
            }
            progTrack.addView(progFill)

            posterWrap.addView(thumb)
            posterWrap.addView(cwScrim)
            posterWrap.addView(playCircle)
            posterWrap.addView(progTrack)

            val metaCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(8))
            }
            val tView = TextView(this).apply {
                text = r.title
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = UiStyle.fontBody(this@MainActivity, 600)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val subText = when {
                r.isSeries && r.episodeNo > 0 && r.positionMs > 10_000L ->
                    "S${r.season.ifBlank { "1" }} E${r.episodeNo} · ${WatchHistoryStore.formatTime(r.positionMs)}"
                r.isSeries && r.episodeNo > 0 ->
                    "S${r.season.ifBlank { "1" }} E${r.episodeNo}"
                r.positionMs > 10_000L ->
                    "Resume ${WatchHistoryStore.formatTime(r.positionMs)}"
                else -> "Open"
            }
            val sView = TextView(this).apply {
                text = subText
                setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                typeface = UiStyle.fontMono(this@MainActivity)
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            metaCol.addView(tView)
            metaCol.addView(sView)

            pill.addView(posterWrap)
            pill.addView(metaCol)
            continueStrip.addView(pill)
        }
    }

    private fun confirmRemoveHistory(mediaLink: String, title: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("Remove from Watch History?")
            .setPositiveButton("Remove") { _, _ ->
                WatchHistoryStore.remove(this, mediaLink)
                renderContinueWatching()
                if (activeTab == Tab.HISTORY) loadCurrentTab()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmRemoveFavorite(link: String, title: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("Remove from My List?")
            .setPositiveButton("Remove") { _, _ ->
                FavoritesStore.remove(this, link)
                heroItem?.let { updateHeroListBtn(it) }
                if (activeTab == Tab.WATCHLIST) loadCurrentTab()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openDetail(item: MovieItem) {
        val i = Intent(this, DetailActivity::class.java).apply {
            putExtra("title", item.title)
            putExtra("link", item.link)
            putExtra("thumbnail", item.thumbnail ?: "")
            putExtra("rating", item.rating ?: "")
            putExtra("year", item.year ?: "")
            putExtra("quality", item.quality ?: "")
            putExtra("isSeries", item.isSeries)
        }
        startActivity(i)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (searchSuggestScroll.visibility == View.VISIBLE) {
            hideSearchSuggestions()
            return
        }
        if (searchExpandedMobile && activeTab != Tab.SEARCH && !UiStyle.isTv(this)) {
            searchExpandedMobile = false
            searchWrap.visibility = View.GONE
            updateBottomNavStyles()
            return
        }
        if (navStack.isNotEmpty()) {
            val prev = navStack.removeAt(navStack.lastIndex)
            navigateTo(prev.tab, prev.page, prev.query, prev.subMode, prev.filterUrl, prev.filterName, pushHistory = false)
            return
        }
        if (activeTab != Tab.FEATURED || currentPage > 1) {
            navigateTo(Tab.FEATURED, 1, "", "latest", "", "", pushHistory = false)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastRootBackMs < 1800L) {
            finish()
        } else {
            lastRootBackMs = now
            Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_SEARCH) {
            if (!UiStyle.isTv(this)) openMobileSearchBar() else showSearchKeyboard()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class GridRowAdapter : BaseAdapter() {
        private var cachedWidth = -1
        private var cachedCols = -1
        private var cachedPosterH = 0

        private fun computePosterHeight(): Int {
            val cols = gridCols.coerceAtLeast(2)
            val availWidth = feedList.width.takeIf { it > 0 }
                ?: (resources.displayMetrics.widthPixels - contentColumn.paddingLeft - contentColumn.paddingRight)
            if (availWidth != cachedWidth || cols != cachedCols || cachedPosterH <= 0) {
                cachedWidth = availWidth
                cachedCols = cols
                val colWidth = ((availWidth - dp(10) * (cols - 1)) / cols).coerceAtLeast(dp(110))
                cachedPosterH = (colWidth * 1.48f).toInt()
            }
            return cachedPosterH
        }

        override fun getCount(): Int {
            val cols = gridCols.coerceAtLeast(2)
            return (movies.size + cols - 1) / cols
        }

        override fun getItem(position: Int): Int = position
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(rowPos: Int, convertView: View?, parent: ViewGroup): View {
            val cols = gridCols.coerceAtLeast(2)
            val posterH = computePosterHeight()
            val rowLayout: LinearLayout
            val slots: MutableList<CardHolder>

            if (convertView == null || (convertView.tag as? List<*>)?.size != cols) {
                rowLayout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(10))
                    layoutParams = AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                slots = ArrayList(cols)
                for (c in 0 until cols) {
                    val holder = createCardHolder(posterH)
                    (holder.card.layoutParams as LinearLayout.LayoutParams).marginEnd = if (c < cols - 1) dp(10) else 0
                    rowLayout.addView(holder.card)
                    slots.add(holder)
                }
                rowLayout.tag = slots
            } else {
                rowLayout = convertView as LinearLayout
                @Suppress("UNCHECKED_CAST")
                slots = rowLayout.tag as MutableList<CardHolder>
            }

            for (c in 0 until cols) {
                val idx = rowPos * cols + c
                val holder = slots[c]
                if (holder.posterFrame.layoutParams.height != posterH) {
                    holder.posterFrame.layoutParams.height = posterH
                }
                val item = movies.getOrNull(idx)
                if (item == null) {
                    holder.card.visibility = View.INVISIBLE
                    holder.card.isFocusable = false
                    holder.card.setOnClickListener(null)
                    holder.card.setOnLongClickListener(null)
                } else {
                    holder.card.visibility = View.VISIBLE
                    holder.card.isFocusable = true
                    holder.title.text = item.title
                    holder.sub.text = listOfNotNull(item.year, item.duration).joinToString(" · ")
                    if (!item.rating.isNullOrBlank()) {
                        holder.ratingPill.visibility = View.VISIBLE
                        holder.ratingText.text = item.rating
                    } else {
                        holder.ratingPill.visibility = View.GONE
                    }
                    if (!item.quality.isNullOrBlank()) {
                        holder.quality.visibility = View.VISIBLE
                        holder.quality.text = item.quality
                    } else {
                        holder.quality.visibility = View.GONE
                    }
                    val isAni = AnimasuClient.isAnimasuUrl(item.link)
                    holder.series.text = if (isAni) "ANIME" else "SERIES"
                    holder.series.visibility = if (isAni || item.isSeries) View.VISIBLE else View.GONE
                    PosterLoader.load(item.thumbnail, holder.img)

                    holder.card.setOnClickListener { openDetail(item) }
                    holder.card.setOnLongClickListener {
                        when (activeTab) {
                            Tab.HISTORY -> {
                                confirmRemoveHistory(item.link, item.title)
                                true
                            }
                            Tab.WATCHLIST -> {
                                confirmRemoveFavorite(item.link, item.title)
                                true
                            }
                            else -> false
                        }
                    }
                }
            }
            return rowLayout
        }

        private fun createCardHolder(posterH: Int): CardHolder {
            val card = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                UiStyle.clipRounded(this, 10)
                UiStyle.attachPressScale(this)
                background = UiStyle.roundedBox(this@MainActivity, UiStyle.SURFACE, UiStyle.BORDER, 10, 1)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnFocusChangeListener { _, hasFocus ->
                    background = UiStyle.roundedBox(
                        this@MainActivity,
                        if (hasFocus) UiStyle.SURFACE_FOCUS else UiStyle.SURFACE,
                        if (hasFocus) UiStyle.ACCENT else UiStyle.BORDER,
                        10,
                        if (hasFocus) 2 else 1
                    )
                }
            }

            val posterFrame = FrameLayout(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, posterH)
            }
            val img = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.parseColor(UiStyle.SURFACE_2))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            val posterFade = View(this@MainActivity).apply {
                background = UiStyle.verticalGradient("#000A0A0B", "#000A0A0B", "#D80A0A0B")
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(68),
                    Gravity.BOTTOM
                )
            }

            // Crisp native vector Mirunema crimson badge top-left
            val mBadge = FrameLayout(this@MainActivity).apply {
                background = UiStyle.roundedBox(this@MainActivity, UiStyle.ACCENT, UiStyle.ACCENT, 4, 0)
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(6), dp(6), 0, 0)
                }
                addView(UiStyle.iconView(this@MainActivity, R.drawable.ic_mirunema_mark, 11, UiStyle.CTA_WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(11), dp(11), Gravity.CENTER)
                })
            }

            val ratingPill = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = UiStyle.roundedBox(this@MainActivity, "#D90A0A0B", UiStyle.BORDER, 5, 1)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START
                ).apply { setMargins(dp(6), 0, 0, dp(6)) }
            }
            val starIco = UiStyle.iconView(this@MainActivity, R.drawable.ic_star, 10, UiStyle.STAR_GOLD).apply {
                (layoutParams as ViewGroup.MarginLayoutParams).marginEnd = dp(3)
            }
            val ratingText = TextView(this@MainActivity).apply {
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                typeface = UiStyle.fontMono(this@MainActivity, bold = true)
            }
            ratingPill.addView(starIco)
            ratingPill.addView(ratingText)

            val qualityBadge = TextView(this@MainActivity).apply {
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                typeface = UiStyle.fontMono(this@MainActivity, bold = true)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = UiStyle.roundedBox(this@MainActivity, "#D90A0A0B", UiStyle.BORDER, 5, 1)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply { setMargins(0, dp(6), dp(6), 0) }
            }

            val seriesBadge = TextView(this@MainActivity).apply {
                text = "SERIES"
                setTextColor(Color.parseColor(UiStyle.ACCENT_BRIGHT))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                typeface = UiStyle.fontMono(this@MainActivity, bold = true)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = UiStyle.roundedBox(this@MainActivity, "#EB2B0B0E", UiStyle.ACCENT, 5, 1)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply { setMargins(0, 0, dp(6), dp(6)) }
            }

            posterFrame.addView(img)
            posterFrame.addView(posterFade)
            posterFrame.addView(mBadge)
            posterFrame.addView(ratingPill)
            posterFrame.addView(qualityBadge)
            posterFrame.addView(seriesBadge)

            val metaBox = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(9))
            }
            val titleView = TextView(this@MainActivity).apply {
                setTextColor(Color.parseColor(UiStyle.INK))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = UiStyle.fontBody(this@MainActivity, 600)
                maxLines = 2
                minLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val subView = TextView(this@MainActivity).apply {
                setTextColor(Color.parseColor(UiStyle.MUTED))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = UiStyle.fontMono(this@MainActivity)
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            }
            metaBox.addView(titleView)
            metaBox.addView(subView)

            card.addView(posterFrame)
            card.addView(metaBox)
            return CardHolder(card, posterFrame, img, ratingPill, ratingText, qualityBadge, seriesBadge, titleView, subView)
        }
    }

    private class CardHolder(
        val card: LinearLayout,
        val posterFrame: FrameLayout,
        val img: ImageView,
        val ratingPill: LinearLayout,
        val ratingText: TextView,
        val quality: TextView,
        val series: TextView,
        val title: TextView,
        val sub: TextView
    )
}
