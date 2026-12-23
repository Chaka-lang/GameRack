package com.gamerack.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private companion object {
        const val REQ_PICK_ROM_FOLDER = 1001
        const val REQ_PICK_ROM_FILE = 1002
        const val REQ_PICK_COVER_IMAGE = 1003
        const val REQ_PICK_BG_IMAGE = 1004
        const val REQ_PICK_WALLPAPER = 1005
        const val REQ_CREATE_BACKUP = 2001
        const val REQ_PICK_BACKUP_FILE = 2002
    }

    private enum class BottomNavTab { LIBRARY, FAVORITES, SETTINGS }

    private lateinit var ui: UiKit
    private lateinit var store: LibraryStore

    private lateinit var titleView: TextView
    private lateinit var searchContainer: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchButton: ImageView
    private lateinit var platformScroll: HorizontalScrollView
    private lateinit var platformStrip: LinearLayout
    private lateinit var platformMore: ImageView
    private lateinit var grid: GridView
    private lateinit var counter: TextView
    private lateinit var empty: TextView
    private lateinit var adapter: GameAdapter
    private lateinit var platformBar: LinearLayout
    private lateinit var metaRow: LinearLayout
    private lateinit var settingsScroll: ScrollView
    private lateinit var settingsContent: LinearLayout
    private lateinit var rootColumn: LinearLayout
    private var wallpaperView: ImageView? = null

    private var activeEditBgPreview: FrameLayout? = null
    private var activeEditRemoveBgBtn: TextView? = null
    private var pendingBackgroundGameId: String? = null

    private val navGlyphs = mutableMapOf<BottomNavTab, HeaderIcon>()
    private val navIcons = mutableMapOf<BottomNavTab, ImageView>()
    private val navLabels = mutableMapOf<BottomNavTab, TextView>()
    private val navIndicators = mutableMapOf<BottomNavTab, View>()

    private val tabLabels = mutableMapOf<String, TextView>()
    private val tabIndicators = mutableMapOf<String, View>()
    private var renderedTabs: List<String> = emptyList()

    private val executor = Executors.newSingleThreadExecutor()

    private var currentPage = BottomNavTab.LIBRARY
    private var selectedPlatform = "Android"
    private var searchQuery = ""
    private var isSearchActive = false
    private var sortMode = SortMode.NAME_ASC
    private var gridColumns = 3
    private var detailsStyle = DETAILS_STYLE_DEFAULT
    private var backCallback: Any? = null

    private var pendingFolderPlatform = "PSP"
    private var pendingFolderEmulator = ""
    private var pendingFilePlatform = "PSP"
    private var pendingFileEmulator = ""
    private var pendingCoverGameId: String? = null
    private var pendingRestoreReplace = true

    private var activeEditGameId: String? = null
    private var activeEditDialog: AlertDialog? = null
    private var activeEditCoverPreview: FrameLayout? = null
    private var activeEditRemoveCoverBtn: TextView? = null
    private var activeEditDescriptionInput: EditText? = null

    private val games = mutableListOf<Game>()
    private val visibleGames = mutableListOf<Game>()
    private val folders = mutableListOf<PlatformFolder>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ui = UiKit(this)
        store = LibraryStore(this)
        sortMode = store.loadSortMode()
        gridColumns = store.loadGridColumns()
        detailsStyle = store.loadDetailsStyle()

        if (savedInstanceState != null) {
            selectedPlatform = savedInstanceState.getString("selected_platform") ?: "Android"
            pendingFolderPlatform = savedInstanceState.getString("pending_folder_platform") ?: "PSP"
            pendingFolderEmulator = savedInstanceState.getString("pending_folder_emulator") ?: ""
            pendingFilePlatform = savedInstanceState.getString("pending_file_platform") ?: "PSP"
            pendingFileEmulator = savedInstanceState.getString("pending_file_emulator") ?: ""
            pendingCoverGameId = savedInstanceState.getString("pending_cover_game_id")
            pendingBackgroundGameId = savedInstanceState.getString("pending_bg_game_id")
            pendingRestoreReplace = savedInstanceState.getBoolean("pending_restore_replace", true)
            currentPage = savedInstanceState.getString("current_page")
                ?.let { name -> BottomNavTab.entries.firstOrNull { it.name == name } }
                ?: BottomNavTab.LIBRARY
        }

        try {
            games.clear()
            games.addAll(store.loadGames())
        } catch (_: Exception) {
            message("Unable to read the saved library.")
        }

        folders.clear()
        folders.addAll(store.loadFolders())

        createInterface()
        applyLibraryWallpaper()
        if (currentPage == BottomNavTab.SETTINGS) {
            showSettingsPage()
        } else {
            refreshLibrary()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("selected_platform", selectedPlatform)
        outState.putString("pending_folder_platform", pendingFolderPlatform)
        outState.putString("pending_folder_emulator", pendingFolderEmulator)
        outState.putString("pending_file_platform", pendingFilePlatform)
        outState.putString("pending_file_emulator", pendingFileEmulator)
        outState.putString("pending_cover_game_id", pendingCoverGameId)
        outState.putString("pending_bg_game_id", pendingBackgroundGameId)
        outState.putBoolean("pending_restore_replace", pendingRestoreReplace)
        outState.putString("current_page", currentPage.name)
    }

    private fun computeActiveTabs(): List<String> {
        val nonAndroid = games
            .map { normalizePlatform(it.platform) }
            .filter { !it.equals("Android", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .sortedWith(
                compareBy<String> { name ->
                    val idx = KNOWN_PLATFORM_ORDER.indexOfFirst {
                        it.equals(name, ignoreCase = true)
                    }
                    if (idx == -1) Int.MAX_VALUE else idx
                }.thenBy { it.lowercase() }
            )

        return if (nonAndroid.isEmpty()) {
            listOf("Android")
        } else {
            listOf("All", "Android") + nonAndroid
        }
    }

    private fun applyRoundedOutline(view: View, cornerDp: Int) {
        val radiusPx = ui.dp(cornerDp).toFloat()
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
    }

    private fun buildCaseBackground(cornerDp: Int): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(UiColors.cardGradTop, UiColors.cardGradMid, UiColors.cardGradBot)
        ).apply {
            cornerRadius = ui.dp(cornerDp).toFloat()
        }
    }

    private fun buildSpineView(widthDp: Int = 7): View {
        return View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.argb(120, 0, 0, 0),
                    Color.argb(55, 0, 0, 0),
                    Color.argb(46, 255, 255, 255),
                    Color.TRANSPARENT
                )
            )
            layoutParams = FrameLayout.LayoutParams(
                ui.dp(widthDp),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
        }
    }

    private fun buildFallbackVisual(
        game: Game,
        iconSizePx: Int,
        badgeTextSize: Float
    ): View {
        return if (game.entryType == EntryType.ROM) {
            ui.label(
                normalizePlatform(game.platform),
                badgeTextSize,
                UiColors.accent,
                true
            ).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = ui.rounded(UiColors.muted, 10, UiColors.border, 1)
                setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4))
                layoutParams = LinearLayout.LayoutParams(iconSizePx, iconSizePx)
            }
        } else {
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                try {
                    setImageDrawable(packageManager.getApplicationIcon(game.packageId))
                } catch (_: Exception) {
                    setImageResource(android.R.drawable.ic_menu_help)
                }
                layoutParams = LinearLayout.LayoutParams(iconSizePx, iconSizePx)
            }
        }
    }

    private fun buildFallbackCardContent(
        game: Game,
        cardWidthPx: Int,
        compact: Boolean
    ): LinearLayout {
        return ui.column().apply {
            gravity = Gravity.CENTER
            val pad = if (compact) ui.dp(6) else ui.dp(8)
            setPadding(pad + ui.dp(2), pad, pad, pad)

            val iconSize = (cardWidthPx * 0.48f).toInt()
            addView(buildFallbackVisual(game, iconSize, if (compact) 10f else 12f))

            addView(
                ui.label(
                    game.title,
                    if (compact) 10f else 11f,
                    UiColors.primary,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(if (compact) 7 else 10), 0, 0)
                }
            )
        }
    }

    private fun createInterface() {
        val root = ui.column().apply {
            setBackgroundColor(UiColors.background)
        }
        rootColumn = root

        val rootFrame = FrameLayout(this)

        wallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            foreground = GradientDrawable().apply {
                setColor(Color.argb(120, 18, 22, 19))
            }
        }
        rootFrame.addView(
            wallpaperView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootFrame.addView(
            root,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }

        val header = ui.row().apply {
            minimumHeight = ui.dp(44)
            setPadding(ui.dp(16), ui.dp(6), ui.dp(10), 0)
        }

        titleView = ui.label("GameRack", 21f, UiColors.primary, true)

        header.addView(
            titleView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        searchContainer = ui.row().apply {
            background = ui.rounded(UiColors.surface, 10)
            setPadding(ui.dp(6), 0, ui.dp(2), 0)
            visibility = View.GONE
        }

        val searchLeadIcon = ui.glyphView(HeaderIcon.SEARCH, UiColors.secondary, sizeDp = 26, paddingDp = 5)

        searchInput = EditText(this).apply {
            hint = "Search by game name..."
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            textSize = 14f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(ui.dp(4), 0, ui.dp(4), 0)

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val next = s?.toString() ?: ""
                    if (next != searchQuery) {
                        searchQuery = next
                        refreshLibrary()
                    }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })

            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    hideKeyboard(this)
                    true
                } else {
                    false
                }
            }
        }

        val closeSearchBtn = ui.iconButton(
            HeaderIcon.CLOSE, "Close search", UiColors.secondary, sizeDp = 32, paddingDp = 8
        ) {
            closeSearch()
        }

        searchContainer.addView(searchLeadIcon)
        searchContainer.addView(
            searchInput,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        )
        searchContainer.addView(closeSearchBtn)

        header.addView(
            searchContainer,
            LinearLayout.LayoutParams(0, ui.dp(36), 1f).apply {
                marginEnd = ui.dp(4)
            }
        )

        searchButton = ui.iconButton(
            HeaderIcon.SEARCH, "Search games", UiColors.primary, sizeDp = 38, paddingDp = 9
        ) {
            openSearch()
        }

        val addButton = ui.iconButton(
            HeaderIcon.ADD, "Add game", UiColors.accent, sizeDp = 38, paddingDp = 8
        ) {
            showAddMenu()
        }

        header.addView(searchButton)
        header.addView(addButton)
        root.addView(header)

        platformBar = ui.row().apply {
            setPadding(ui.dp(16), ui.dp(2), ui.dp(8), 0)
        }

        platformScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(ui.dp(20))
        }

        platformStrip = ui.row()
        platformScroll.addView(platformStrip)

        platformMore = ui.iconButton(
            HeaderIcon.CHEVRON_RIGHT, "More platforms", UiColors.secondary, sizeDp = 28, paddingDp = 6
        ) {
            platformScroll.smoothScrollBy(ui.dp(120), 0)
        }.apply {
            visibility = View.GONE
        }

        platformScroll.setOnScrollChangeListener { _, _, _, _, _ -> updatePlatformScrollHint() }
        platformScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            platformScroll.post { updatePlatformScrollHint() }
        }

        platformBar.addView(
            platformScroll,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        platformBar.addView(platformMore)
        root.addView(platformBar)

        metaRow = ui.row().apply {
            minimumHeight = ui.dp(34)
            setPadding(ui.dp(18), 0, ui.dp(10), ui.dp(4))
        }

        counter = ui.label("0 games", 13f, UiColors.secondary)
        metaRow.addView(
            counter,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        metaRow.addView(
            ui.iconButton(HeaderIcon.SORT, "Sort games", UiColors.secondary, sizeDp = 34, paddingDp = 7) {
                showSortMenu(it)
            }
        )
        metaRow.addView(
            ui.iconButton(HeaderIcon.GRID, "Grid columns", UiColors.secondary, sizeDp = 34, paddingDp = 7) {
                showGridMenu(it)
            }
        )
        root.addView(metaRow)

        val content = FrameLayout(this)

        grid = GridView(this).apply {
            numColumns = gridColumns
            horizontalSpacing = ui.dp(11)
            verticalSpacing = ui.dp(15)
            setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(16))
            clipToPadding = false
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
        }

        adapter = GameAdapter()
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ ->
            visibleGames.getOrNull(position)?.let { openGame(it) }
        }

        empty = ui.label("", 16f, UiColors.secondary).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(25), ui.dp(20), ui.dp(25), ui.dp(20))
        }

        content.addView(grid)
        content.addView(empty)

        settingsScroll = ScrollView(this).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = false
        }
        settingsContent = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(6), ui.dp(18), ui.dp(18))
        }
        settingsScroll.addView(settingsContent)
        content.addView(settingsScroll)

        root.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val bottomBar = ui.column().apply {
            setBackgroundColor(UiColors.surface)
        }

        val bottomDivider = View(this).apply {
            setBackgroundColor(Color.argb(110, 69, 82, 72))
        }
        bottomBar.addView(
            bottomDivider,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ui.dp(1)
            )
        )

        val bottom = ui.row().apply {
            setPadding(ui.dp(6), ui.dp(3), ui.dp(6), ui.dp(4))
        }

        listOf(
            BottomNavTab.LIBRARY,
            BottomNavTab.FAVORITES,
            BottomNavTab.SETTINGS
        ).forEach { tab ->
            bottom.addView(
                buildBottomNavItem(tab),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        bottomBar.addView(bottom)
        root.addView(bottomBar)
        setContentView(rootFrame)
        root.requestApplyInsets()
    }

    private fun buildBottomNavItem(tab: BottomNavTab): LinearLayout {
        val (glyph, title, description) = when (tab) {
            BottomNavTab.LIBRARY -> Triple(HeaderIcon.LIBRARY, "Library", "Open library page")
            BottomNavTab.FAVORITES -> Triple(HeaderIcon.HEART, "Favorites", "Open favorites page")
            BottomNavTab.SETTINGS -> Triple(HeaderIcon.GEAR, "Settings", "Open settings page")
        }

        val item = ui.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(4), ui.dp(7), ui.dp(4), ui.dp(5))
            isClickable = true
            isFocusable = true
            background = ui.selectableRounded(Color.TRANSPARENT, 14)
            contentDescription = description
            setOnClickListener { onBottomNavClicked(tab) }
        }

        val icon = ui.glyphView(glyph, UiColors.secondary, sizeDp = 24, paddingDp = 3)
        val label = ui.label(title, 11f, UiColors.secondary).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, ui.dp(1), 0, 0)
        }
        val indicator = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = ui.dp(2).toFloat()
                setColor(Color.TRANSPARENT)
            }
        }

        item.addView(
            icon,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )
        item.addView(
            label,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        item.addView(
            indicator,
            LinearLayout.LayoutParams(ui.dp(26), ui.dp(3)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = ui.dp(3)
            }
        )

        navGlyphs[tab] = glyph
        navIcons[tab] = icon
        navLabels[tab] = label
        navIndicators[tab] = indicator
        return item
    }

    private fun onBottomNavClicked(tab: BottomNavTab) {
        if (tab == currentPage) {
            return
        }
        currentPage = tab
        when (tab) {
            BottomNavTab.LIBRARY, BottomNavTab.FAVORITES -> showLibraryPage()
            BottomNavTab.SETTINGS -> showSettingsPage()
        }
    }

    private fun showLibraryPage() {
        settingsScroll.visibility = View.GONE
        grid.visibility = View.VISIBLE
        platformBar.visibility = View.VISIBLE
        metaRow.visibility = View.VISIBLE
        searchButton.visibility = View.VISIBLE
        updateBottomNav()
        refreshLibrary()
    }

    private fun showSettingsPage() {
        if (isSearchActive) {
            closeSearch()
        }
        hideKeyboardIfShown()
        settingsScroll.visibility = View.VISIBLE
        grid.visibility = View.GONE
        empty.visibility = View.GONE
        platformBar.visibility = View.GONE
        metaRow.visibility = View.GONE
        searchButton.visibility = View.GONE
        updateBottomNav()
        renderSettingsContent()
    }

    private fun hideKeyboardIfShown() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        currentFocus?.let { imm?.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun renderSettingsContent() {
        settingsContent.removeAllViews()

        val romCount = games.count { it.entryType == EntryType.ROM }
        val appCount = games.size - romCount
        val coverCount = games.count { it.coverPath.isNotBlank() }
        val activePlatforms = computeActiveTabs()
            .filter { it != "All" }
            .joinToString(", ")
            .ifEmpty { "None yet" }

        settingsContent.addView(sectionHeader("Library"))
        settingsContent.addView(settingStatRow("Games", "${games.size}"))
        settingsContent.addView(settingStatRow("Android apps", "$appCount"))
        settingsContent.addView(settingStatRow("ROM games", "$romCount"))
        settingsContent.addView(settingStatRow("Favorites", "${games.count { it.favorite }}"))
        settingsContent.addView(settingStatRow("Custom covers", "$coverCount"))
        settingsContent.addView(settingStatRow("ROM folders", "${folders.size}"))
        settingsContent.addView(settingStatRow("Platforms", activePlatforms))

        settingsContent.addView(sectionHeader("Wallpaper"))
        settingsContent.addView(
            settingActionRow(
                "Library wallpaper",
                if (store.loadWallpaper().isNotBlank()) "Custom image" else "Dark Forest default"
            ) { startWallpaperPicker() },
            rowSpacing()
        )
        settingsContent.addView(
            settingActionRow(
                "Reset wallpaper",
                "Back to default"
            ) { resetWallpaper() },
            rowSpacing()
        )

        settingsContent.addView(sectionHeader("Details style"))
        settingsContent.addView(
            settingActionRow(
                "Game details style",
                DETAILS_STYLE_LABELS.getOrElse(detailsStyle) { DETAILS_STYLE_LABELS[0] }
            ) { showDetailsStyleDialog() },
            rowSpacing()
        )
        settingsContent.addView(
            ui.label(
                "How the background of the game details window looks. Works with any chosen background or cover artwork.",
                11f,
                UiColors.secondary
            ).apply {
                setPadding(ui.dp(2), ui.dp(10), ui.dp(2), 0)
            }
        )

        settingsContent.addView(sectionHeader("Library data"))
        settingsContent.addView(backupButton(), rowSpacing())
        settingsContent.addView(restoreButton(), rowSpacing())
        settingsContent.addView(
            ui.label(
                "Backup packs games, folders, settings and covers into one .zip file you can keep anywhere.",
                11f,
                UiColors.secondary
            ).apply {
                setPadding(ui.dp(2), ui.dp(10), ui.dp(2), 0)
            }
        )

        settingsContent.addView(sectionHeader("About"))
        settingsContent.addView(settingStatRow("Version", "0.2.3 Alpha"))
        settingsContent.addView(settingStatRow("Build", "Development 05"))
        settingsContent.addView(settingStatRow("Theme", "Dark Forest"))
        settingsContent.addView(settingStatRow("Layout", "Physical Case Grid"))
    }

    private fun sectionHeader(title: String): TextView {
        return ui.label(title.uppercase(), 12f, UiColors.accent, true).apply {
            setPadding(ui.dp(2), ui.dp(18), ui.dp(2), ui.dp(8))
        }
    }

    private fun settingStatRow(labelText: String, valueText: String): LinearLayout {
        val row = ui.row().apply {
            setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(8))
        }
        row.addView(
            ui.label(labelText, 14f, UiColors.secondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(ui.label(valueText, 14f, UiColors.primary, true).apply {
            gravity = Gravity.END
        })
        return row
    }

    private fun settingActionRow(
        title: String,
        value: String,
        onClick: (View) -> Unit
    ): LinearLayout {
        val row = ui.row().apply {
            setPadding(ui.dp(12), ui.dp(12), ui.dp(8), ui.dp(12))
            background = ui.selectableRounded(UiColors.surface, 12, UiColors.border, 1)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick(this) }
        }
        row.addView(
            ui.label(title, 14f, UiColors.primary, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(ui.label(value, 13f, UiColors.secondary).apply {
            gravity = Gravity.CENTER_VERTICAL
        })
        row.addView(
            ui.glyphView(HeaderIcon.CHEVRON_RIGHT, UiColors.secondary, sizeDp = 18, paddingDp = 3)
        )
        return row
    }

    private fun rowSpacing(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = ui.dp(8)
        }
    }

    private fun backupButton(): TextView {
        return ui.label("Backup library", 14f, UiColors.background, true).apply {
            gravity = Gravity.CENTER
            background = ui.selectableRounded(UiColors.accent, 12)
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { startBackup() }
        }
    }

    private fun restoreButton(): TextView {
        return ui.label("Restore from backup", 14f, UiColors.accent, true).apply {
            gravity = Gravity.CENTER
            background = ui.selectableRounded(UiColors.muted, 12, UiColors.border, 1)
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { startRestoreFlow() }
        }
    }

    private fun applyLibraryWallpaper() {
        val path = store.loadWallpaper()
        if (path.isBlank()) {
            wallpaperView?.visibility = View.GONE
            rootColumn.setBackgroundColor(UiColors.background)
            return
        }

        val cached = CoverManager.getCachedBitmap(path)
        if (cached != null) {
            showWallpaper(cached)
            return
        }

        CoverManager.loadBitmapAsync(this, path, executor) { bitmap ->
            if (isFinishing || isDestroyed) return@loadBitmapAsync
            if (bitmap != null) {
                showWallpaper(bitmap)
            }
        }
    }

    private fun showWallpaper(bitmap: Bitmap) {
        rootColumn.setBackgroundColor(Color.TRANSPARENT)
        wallpaperView?.apply {
            visibility = View.VISIBLE
            setImageBitmap(bitmap)
        }
    }

    private fun startWallpaperPicker() {
        launchImagePicker(REQ_PICK_WALLPAPER) {
            message("Image picker unavailable.")
        }
    }

    private fun handleWallpaperPicked(uri: Uri) {
        val previous = store.loadWallpaper()
        val progress = AlertDialog.Builder(this)
            .setTitle("Setting wallpaper")
            .setMessage("Resizing image…")
            .setCancelable(false)
            .show()

        executor.execute {
            val saved = CoverManager.saveWallpaperImage(this, uri, previous)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (saved == null) {
                    message("Unable to load selected image.")
                    return@runOnUiThread
                }
                store.saveWallpaper(saved)
                applyLibraryWallpaper()
                if (currentPage == BottomNavTab.SETTINGS) {
                    renderSettingsContent()
                }
                message("Library wallpaper updated.")
            }
        }
    }

    private fun resetWallpaper() {
        val previous = store.loadWallpaper()
        if (previous.isBlank()) {
            message("Already using the default background.")
            return
        }
        executor.execute {
            CoverManager.deleteCover(this, previous)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                store.clearWallpaper()
                applyLibraryWallpaper()
                if (currentPage == BottomNavTab.SETTINGS) {
                    renderSettingsContent()
                }
                message("Wallpaper reset to default.")
            }
        }
    }

    private fun startBackgroundPicker(game: Game) {
        pendingBackgroundGameId = game.id
        launchImagePicker(REQ_PICK_BG_IMAGE) {
            pendingBackgroundGameId = null
            message("Image picker unavailable.")
        }
    }

    private fun handleBackgroundPicked(uri: Uri) {
        val targetId = pendingBackgroundGameId
        pendingBackgroundGameId = null
        val targetGame = targetId?.let { id -> games.firstOrNull { it.id == id } }
        if (targetGame == null) {
            message("Game no longer in library.")
            return
        }

        val previousPath = targetGame.backgroundPath
        executor.execute {
            val savedPath = CoverManager.saveBackgroundImage(
                context = this,
                sourceUri = uri,
                gameId = targetGame.id,
                previousPath = previousPath
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (savedPath == null) {
                    message("Unable to load selected image.")
                    return@runOnUiThread
                }
                if (games.none { it.id == targetGame.id }) {
                    CoverManager.deleteCover(this, savedPath)
                    return@runOnUiThread
                }
                targetGame.backgroundPath = savedPath
                store.saveGames(games)
                activeEditBgPreview?.let { renderEditBgPreview(it, targetGame) }
                activeEditRemoveBgBtn?.visibility = View.VISIBLE
                message("Background updated.")
            }
        }
    }

    private fun updateBottomNav() {
        val activeTab = currentPage
        BottomNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val tint = if (selected) UiColors.accent else UiColors.secondary

            navGlyphs[tab]?.let { glyph ->
                navIcons[tab]?.setImageDrawable(VectorGlyphDrawable(glyph, tint))
            }
            navLabels[tab]?.apply {
                setTextColor(tint)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
            (navIndicators[tab]?.background as? GradientDrawable)?.setColor(
                if (selected) UiColors.accent else Color.TRANSPARENT
            )
        }
    }

    private fun rebuildPlatformTabs(activeTabs: List<String>) {
        renderedTabs = activeTabs
        platformStrip.removeAllViews()
        tabLabels.clear()
        tabIndicators.clear()

        activeTabs.forEachIndexed { index, tabName ->
            val tabView = ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(ui.dp(2), ui.dp(4), ui.dp(2), ui.dp(2))
                setOnClickListener {
                    if (!selectedPlatform.equals(tabName, ignoreCase = true)) {
                        selectedPlatform = tabName
                        updatePlatformTabs()
                        refreshLibrary()
                    }
                }
            }

            val textView = ui.label(tabName, 14f, UiColors.secondary, false)
            val indicator = View(this).apply { setBackgroundColor(Color.TRANSPARENT) }

            tabView.addView(textView)
            tabView.addView(
                indicator,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(2)).apply {
                    topMargin = ui.dp(3)
                }
            )

            platformStrip.addView(
                tabView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = if (index == activeTabs.lastIndex) ui.dp(6) else ui.dp(18)
                }
            )

            tabLabels[tabName] = textView
            tabIndicators[tabName] = indicator
        }

        platformScroll.post {
            if (!platformScroll.canScrollHorizontally(1)) {
                platformScroll.scrollTo(0, 0)
            }
            updatePlatformScrollHint()
        }
    }

    private fun updatePlatformTabs() {
        renderedTabs.forEach { tabName ->
            val selected = tabName.equals(selectedPlatform, ignoreCase = true)
            tabLabels[tabName]?.apply {
                setTextColor(if (selected) UiColors.primary else UiColors.secondary)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
            tabIndicators[tabName]?.setBackgroundColor(
                if (selected) UiColors.accent else Color.TRANSPARENT
            )
        }
    }

    private fun updatePlatformScrollHint() {
        val target = if (platformScroll.canScrollHorizontally(1)) View.VISIBLE else View.GONE
        if (platformMore.visibility != target) {
            platformMore.visibility = target
        }
    }

    private fun openSearch() {
        if (isSearchActive) return
        isSearchActive = true
        titleView.visibility = View.GONE
        searchButton.visibility = View.GONE
        searchContainer.visibility = View.VISIBLE
        searchInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        registerSearchBackCallback()
    }

    private fun closeSearch() {
        if (!isSearchActive) return
        isSearchActive = false
        hideKeyboard(searchInput)
        searchInput.clearFocus()
        searchQuery = ""
        if (searchInput.text.isNotEmpty()) {
            searchInput.setText("")
        }
        searchContainer.visibility = View.GONE
        titleView.visibility = View.VISIBLE
        searchButton.visibility = View.VISIBLE
        unregisterSearchBackCallback()
        refreshLibrary()
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun registerSearchBackCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallback == null) {
            val callback = OnBackInvokedCallback { closeSearch() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
            backCallback = callback
        }
    }

    private fun unregisterSearchBackCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backCallback = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isSearchActive) {
            closeSearch()
            return
        }
        if (currentPage == BottomNavTab.SETTINGS) {
            currentPage = BottomNavTab.LIBRARY
            showLibraryPage()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun showSortMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        SortMode.entries.forEach { mode ->
            menu.menu.add(0, mode.id, mode.id, mode.label).apply {
                isChecked = mode == sortMode
            }
        }
        menu.menu.setGroupCheckable(0, true, true)
        menu.setOnMenuItemClickListener { item ->
            val chosen = SortMode.entries.firstOrNull { it.id == item.itemId }
                ?: return@setOnMenuItemClickListener false
            if (chosen != sortMode) {
                sortMode = chosen
                store.saveSortMode(sortMode)
                refreshLibrary()
                if (currentPage == BottomNavTab.SETTINGS) {
                    renderSettingsContent()
                }
            }
            true
        }
        menu.show()
    }

    private fun showGridMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf(2, 3, 4).forEach { cols ->
            menu.menu.add(0, cols, cols, "$cols columns").apply {
                isChecked = cols == gridColumns
            }
        }
        menu.menu.setGroupCheckable(0, true, true)
        menu.setOnMenuItemClickListener { item ->
            val cols = item.itemId
            if (cols in 2..4 && cols != gridColumns) {
                gridColumns = cols
                store.saveGridColumns(gridColumns)
                grid.numColumns = gridColumns
                grid.requestLayout()
                adapter.notifyDataSetChanged()
                if (currentPage == BottomNavTab.SETTINGS) {
                    renderSettingsContent()
                }
            }
            true
        }
        menu.show()
    }

    private fun refreshLibrary() {
        val activeTabs = computeActiveTabs()
        selectedPlatform = activeTabs.firstOrNull {
            it.equals(selectedPlatform, ignoreCase = true)
        } ?: activeTabs.first()

        if (activeTabs != renderedTabs) {
            rebuildPlatformTabs(activeTabs)
        }
        updatePlatformTabs()

        val query = searchQuery.trim()

        val favoritesPage = currentPage == BottomNavTab.FAVORITES

        val filtered = games.withIndex().filter { (_, game) ->
            val matchesFavorite = !favoritesPage || game.favorite
            val matchesPlatform = selectedPlatform == "All" ||
                normalizePlatform(game.platform).equals(selectedPlatform, ignoreCase = true)
            val matchesSearch = query.isEmpty() ||
                game.title.contains(query, ignoreCase = true)
            matchesFavorite && matchesPlatform && matchesSearch
        }

        val ordered = when (sortMode) {
            SortMode.NAME_ASC -> filtered
                .sortedBy { it.value.title.lowercase() }
                .map { it.value }

            SortMode.NAME_DESC -> filtered
                .sortedByDescending { it.value.title.lowercase() }
                .map { it.value }

            SortMode.FAVORITES_FIRST -> filtered
                .sortedWith(
                    compareByDescending<IndexedValue<Game>> { it.value.favorite }
                        .thenBy { it.value.title.lowercase() }
                )
                .map { it.value }

            SortMode.RECENTLY_ADDED -> filtered
                .sortedByDescending { it.index }
                .map { it.value }
        }

        visibleGames.clear()
        visibleGames.addAll(ordered)

        val count = visibleGames.size
        counter.text = if (count == 1) "1 game" else "$count games"

        empty.text = when {
            query.isNotEmpty() ->
                "No games named \"$query\"."

            favoritesPage && selectedPlatform != "All" ->
                "No favorite $selectedPlatform games yet."

            favoritesPage ->
                "No favorites yet.\n\nFavorite a game to see it here."

            selectedPlatform != "All" ->
                "No $selectedPlatform games yet.\n\nTap + to add ROMs."

            else ->
                "Your rack is empty.\n\nTap + to add Android games or ROM folders."
        }

        empty.visibility = if (count == 0) View.VISIBLE else View.GONE
        updateBottomNav()
        adapter.notifyDataSetChanged()
    }

    inner class GameAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleGames.size
        override fun getItem(position: Int): Game = visibleGames[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val game = getItem(position)
            val isNew = convertView == null
            val card = (convertView as? FrameLayout) ?: FrameLayout(this@MainActivity)
            if (isNew) {
                applyRoundedOutline(card, 6)
                card.background = buildCaseBackground(6)
                card.foreground = ui.rounded(Color.TRANSPARENT, 6, UiColors.border, 1)
            }
            card.removeAllViews()
            card.tag = game.id

            val spacingTotal = ui.dp(11) * (gridColumns - 1)
            val available = parent.width - parent.paddingLeft - parent.paddingRight - spacingTotal
            val width = if (available > 0) available / gridColumns else ui.dp(105)

            card.layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (width * 1.5f).toInt()
            )

            val coverPath = game.coverPath
            val cachedCover = if (coverPath.isNotBlank()) {
                CoverManager.getCachedBitmap(coverPath)
            } else {
                null
            }

            if (cachedCover != null) {
                val coverView = ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(cachedCover)
                }
                card.addView(
                    coverView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            } else {
                val fallbackView = buildFallbackCardContent(
                    game = game,
                    cardWidthPx = width,
                    compact = gridColumns >= 4
                )
                card.addView(
                    fallbackView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )

                if (coverPath.isNotBlank()) {
                    val coverView = ImageView(this@MainActivity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        visibility = View.GONE
                        tag = coverPath
                    }
                    card.addView(
                        coverView,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    CoverManager.loadBitmapAsync(
                        context = this@MainActivity,
                        coverPath = coverPath,
                        executor = executor
                    ) { bitmap ->
                        if (isFinishing || isDestroyed) return@loadBitmapAsync
                        if (card.tag == game.id && coverView.tag == coverPath && bitmap != null) {
                            coverView.setImageBitmap(bitmap)
                            coverView.visibility = View.VISIBLE
                            fallbackView.visibility = View.GONE
                        }
                    }
                }
            }

            card.addView(buildSpineView(7))

            if (game.favorite) {
                val heartSize = if (gridColumns >= 4) ui.dp(22) else ui.dp(28)
                val badgeBg = if (coverPath.isNotBlank()) {
                    Color.argb(215, 18, 22, 19)
                } else {
                    UiColors.background
                }
                val heart = ui.label(
                    "♥",
                    if (gridColumns >= 4) 13f else 17f,
                    UiColors.accent
                ).apply {
                    gravity = Gravity.CENTER
                    background = ui.rounded(badgeBg, 20, UiColors.border, 1)
                }
                card.addView(
                    heart,
                    FrameLayout.LayoutParams(
                        heartSize,
                        heartSize,
                        Gravity.END or Gravity.BOTTOM
                    ).apply {
                        setMargins(0, 0, ui.dp(6), ui.dp(6))
                    }
                )
            }

            card.contentDescription = game.title
            return card
        }
    }

    private fun showAddMenu() {
        val options = arrayOf(
            "Android app",
            "Scan ROM folder (auto)",
            "Add single ROM file",
            "Rescan linked folders (${folders.size})"
        )
        AlertDialog.Builder(this)
            .setTitle("Add to GameRack")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> openAppPicker()
                    1 -> startRomFolderFlow()
                    2 -> startRomFileFlow()
                    3 -> rescanAllFolders()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openAppPicker() {
        val progress = AlertDialog.Builder(this)
            .setTitle("Add Android games")
            .setMessage("Loading installed applications…")
            .setCancelable(false)
            .show()

        executor.execute {
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                @Suppress("DEPRECATION")
                val results = packageManager.queryIntentActivities(intent, 0)
                val apps = results
                    .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
                    .filter { it.first != packageName }
                    .distinctBy { it.first }
                    .sortedBy { it.second.lowercase() }

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progress.dismiss()

                    val available = apps.filter { app ->
                        games.none { it.entryType == EntryType.APP && it.packageId == app.first }
                    }
                    if (available.isEmpty()) {
                        message("No additional applications found.")
                        return@runOnUiThread
                    }

                    showSearchableAppDialog(available)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        progress.dismiss()
                        message("Unable to load applications.")
                    }
                }
            }
        }
    }

    private fun showSearchableAppDialog(available: List<Pair<String, String>>) {
        val container = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(4))
        }

        val filterInput = EditText(this).apply {
            hint = "Search app by name..."
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            isSingleLine = true
        }

        val hideEmulators = CheckBox(this).apply {
            text = "Hide known emulators"
            setTextColor(UiColors.secondary)
            isChecked = true
            setPadding(0, ui.dp(4), 0, ui.dp(4))
        }

        val listView = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
        }

        val selectedPackages = mutableSetOf<String>()
        var filtered = available

        val listAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_multiple_choice,
            mutableListOf<String>()
        )
        listView.adapter = listAdapter

        fun updateList() {
            val q = filterInput.text.toString().trim()
            filtered = available.filter { (pkg, name) ->
                val matchesQuery = q.isEmpty() || name.contains(q, ignoreCase = true)
                val allowed = !hideEmulators.isChecked || pkg !in ALL_KNOWN_EMULATOR_PACKAGES
                matchesQuery && allowed
            }
            listAdapter.clear()
            listAdapter.addAll(filtered.map { it.second })
            listAdapter.notifyDataSetChanged()
            listView.clearChoices()
            filtered.forEachIndexed { idx, app ->
                if (app.first in selectedPackages) {
                    listView.setItemChecked(idx, true)
                }
            }
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            val pkg = filtered.getOrNull(position)?.first ?: return@setOnItemClickListener
            if (listView.isItemChecked(position)) {
                selectedPackages.add(pkg)
            } else {
                selectedPackages.remove(pkg)
            }
        }

        filterInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateList()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        hideEmulators.setOnCheckedChangeListener { _, _ -> updateList() }

        updateList()

        container.addView(filterInput)
        container.addView(hideEmulators)
        container.addView(
            listView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(340))
        )

        AlertDialog.Builder(this)
            .setTitle("Select apps")
            .setView(container)
            .setPositiveButton("Add") { _, _ ->
                if (selectedPackages.isEmpty()) return@setPositiveButton
                available.forEach { (pkg, label) ->
                    if (pkg in selectedPackages) {
                        games.add(
                            Game(
                                id = "app:$pkg",
                                entryType = EntryType.APP,
                                packageId = pkg,
                                title = label,
                                platform = "Android"
                            )
                        )
                    }
                }
                currentPage = BottomNavTab.LIBRARY
                selectedPlatform = if (computeActiveTabs().contains("All")) "All" else "Android"
                store.saveGames(games)
                if (isSearchActive) closeSearch() else refreshLibrary()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startRomFolderFlow() {
        pickPlatform("Folder platform", "PSP", includeAndroid = false) { platform ->
            pickEmulator(platform, RomManager.findDefaultEmulator(packageManager, platform)) { emuPkg ->
                pendingFolderPlatform = platform
                pendingFolderEmulator = emuPkg
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_PICK_ROM_FOLDER)
                } catch (_: Exception) {
                    message("File picker unavailable.")
                }
            }
        }
    }

    private fun startRomFileFlow() {
        pickPlatform("ROM platform", "PSP", includeAndroid = false) { platform ->
            pickEmulator(platform, RomManager.findDefaultEmulator(packageManager, platform)) { emuPkg ->
                pendingFilePlatform = platform
                pendingFileEmulator = emuPkg
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_PICK_ROM_FILE)
                } catch (_: Exception) {
                    message("File picker unavailable.")
                }
            }
        }
    }

    /**
     * Picks artwork through the system photo picker on Android 13+, which
     * unifies the phone's gallery apps (stock gallery, Google Photos and
     * others) in one searchable place. Falls back to the classic document
     * picker on older Androids or when the photo picker is unavailable.
     * JPEG, PNG, WebP, HEIC and GIF are all accepted.
     */
    private fun buildImagePickerIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
            }
        } else {
            buildDocumentImagePickerIntent()
        }
    }

    private fun buildDocumentImagePickerIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun launchImagePicker(requestCode: Int, onUnavailable: () -> Unit) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(buildImagePickerIntent(), requestCode)
        } catch (_: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        buildDocumentImagePickerIntent(),
                        requestCode
                    )
                } catch (_: Exception) {
                    onUnavailable()
                }
            } else {
                onUnavailable()
            }
        }
    }

    private fun startCoverPicker(game: Game) {
        pendingCoverGameId = game.id
        launchImagePicker(REQ_PICK_COVER_IMAGE) {
            pendingCoverGameId = null
            message("Image picker unavailable.")
        }
    }

    private fun startAutoFetchDialog(game: Game, initialQuery: String) {
        val wrapper = ui.column().apply {
            setPadding(ui.dp(22), ui.dp(10), ui.dp(22), ui.dp(4))
        }
        val input = EditText(this).apply {
            setText(initialQuery.ifBlank { game.title })
            setSelection(text.length)
            hint = "Game title to search online"
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            isSingleLine = true
        }
        wrapper.addView(
            ui.label("Search Steam & Wikipedia for cover + short description.", 12f, UiColors.secondary).apply {
                setPadding(0, 0, 0, ui.dp(8))
            }
        )
        wrapper.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Auto-fetch online")
            .setView(wrapper)
            .setPositiveButton("Search") { _, _ ->
                val query = input.text.toString().trim()
                if (query.isEmpty()) {
                    message("Enter a game title first.")
                    return@setPositiveButton
                }
                runMetadataSearch(game, query)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runMetadataSearch(game: Game, query: String) {
        val progress = AlertDialog.Builder(this)
            .setTitle("Searching online")
            .setMessage("Looking up \"$query\"…")
            .setCancelable(false)
            .show()

        executor.execute {
            val candidates = MetadataFetcher.search(query)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (candidates.isEmpty()) {
                    message("No matches found for \"$query\".")
                    return@runOnUiThread
                }
                showMetadataResultsDialog(game, candidates)
            }
        }
    }

    private fun showMetadataResultsDialog(
        game: Game,
        candidates: List<MetadataCandidate>
    ) {
        val container = ui.column().apply {
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(4))
        }

        val autoFillDesc = CheckBox(this).apply {
            text = "Auto-fill game description"
            setTextColor(UiColors.primary)
            isChecked = true
        }

        val noteText = if (game.description.isNotBlank()) {
            "Tap a match to apply. Existing description will be replaced if checked."
        } else {
            "Tap a match to apply artwork and description together."
        }

        container.addView(autoFillDesc)
        container.addView(
            ui.label(noteText, 11f, UiColors.secondary).apply {
                setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(8))
            }
        )

        val listView = ListView(this)
        val resultAdapter = object : BaseAdapter() {
            override fun getCount(): Int = candidates.size
            override fun getItem(position: Int): MetadataCandidate = candidates[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = getItem(position)
                val rowView = ui.column().apply {
                    setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
                }
                val titleRow = ui.row()
                titleRow.addView(
                    ui.label(item.title, 14f, UiColors.primary, true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                titleRow.addView(
                    ui.label(item.source.label, 11f, UiColors.accent, true).apply {
                        background = ui.rounded(UiColors.muted, 6, UiColors.border, 1)
                        setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(2))
                    }
                )
                rowView.addView(titleRow)

                val subText = when {
                    item.source == MetadataSource.STEAM ->
                        "Cover & short description fetched on select."
                    item.description.isNotBlank() ->
                        item.description
                    else ->
                        "No description snippet available."
                }
                val coverTag = if (item.coverUrls.isNotEmpty()) "Cover available" else "No cover"
                rowView.addView(
                    ui.label("$coverTag • $subText", 12f, UiColors.secondary).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, ui.dp(4), 0, 0)
                    }
                )
                return rowView
            }
        }
        listView.adapter = resultAdapter

        container.addView(
            listView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(340))
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Select online match")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val chosen = candidates.getOrNull(position) ?: return@setOnItemClickListener
            val applyDesc = autoFillDesc.isChecked
            dialog.dismiss()
            applyMetadataCandidate(game, chosen, applyDesc)
        }

        dialog.show()
    }

    private fun applyMetadataCandidate(
        game: Game,
        candidate: MetadataCandidate,
        applyDescription: Boolean
    ) {
        val progress = AlertDialog.Builder(this)
            .setTitle("Applying metadata")
            .setMessage("Downloading cover and description…")
            .setCancelable(false)
            .show()

        val previousCover = game.coverPath

        executor.execute {
            val resolved = MetadataFetcher.resolveCandidate(candidate)
            val imageBytes = MetadataFetcher.downloadFirstValidImage(resolved.coverUrls)
            val savedCover = if (imageBytes != null) {
                CoverManager.saveCoverFromBytes(
                    context = this,
                    imageBytes = imageBytes,
                    gameId = game.id,
                    previousPath = previousCover
                )
            } else {
                null
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()

                if (games.none { it.id == game.id }) {
                    if (savedCover != null) {
                        CoverManager.deleteCover(this, savedCover)
                    }
                    return@runOnUiThread
                }

                val coverUpdated = savedCover != null
                val descUpdated = applyDescription && resolved.description.isNotBlank()

                if (savedCover != null) {
                    game.coverPath = savedCover
                }
                if (descUpdated) {
                    game.description = resolved.description
                }

                if (coverUpdated || descUpdated) {
                    store.saveGames(games)
                    refreshLibrary()

                    if (activeEditGameId == game.id) {
                        if (coverUpdated) {
                            activeEditCoverPreview?.let { renderEditCoverPreview(it, game) }
                            activeEditRemoveCoverBtn?.visibility = View.VISIBLE
                        }
                        if (descUpdated) {
                            activeEditDescriptionInput?.setText(game.description)
                        }
                    }
                }

                val summary = when {
                    coverUpdated && descUpdated -> "Cover & description updated."
                    coverUpdated && applyDescription -> "Cover updated. No description found."
                    coverUpdated -> "Cover updated."
                    descUpdated -> "Description updated. Cover unavailable."
                    else -> "No cover or description could be applied."
                }
                message(summary)
            }
        }
    }

    private fun pickPlatform(
        dialogTitle: String,
        current: String,
        includeAndroid: Boolean,
        onChosen: (String) -> Unit
    ) {
        val existing = games.map { normalizePlatform(it.platform) }.distinctBy { it.lowercase() }
        val baseList = (KNOWN_PLATFORM_ORDER + existing)
            .distinctBy { it.lowercase() }
            .filter { includeAndroid || !it.equals("Android", ignoreCase = true) }
        val options = (baseList + "Custom platform…").toTypedArray()
        val selectedIdx = options.indexOfFirst { it.equals(current, ignoreCase = true) }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setSingleChoiceItems(options, selectedIdx) { dialog, which ->
                dialog.dismiss()
                if (which == options.lastIndex) {
                    showCustomPlatformDialog(current, onChosen)
                } else {
                    onChosen(normalizePlatform(options[which]))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickEmulator(
        platform: String,
        currentPkg: String,
        onChosen: (String) -> Unit
    ) {
        val emulators = RomManager.findInstalledEmulators(packageManager, platform)
        if (emulators.isEmpty()) {
            message("No launcher apps found for emulator.")
            onChosen("")
            return
        }

        val labels = (emulators.map { it.second } + "None (pick later)").toTypedArray()
        val currentIdx = emulators.indexOfFirst { it.first == currentPkg }.let {
            if (it >= 0) it else labels.lastIndex
        }

        AlertDialog.Builder(this)
            .setTitle("Emulator for $platform")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                dialog.dismiss()
                val chosenPkg = if (which == labels.lastIndex) "" else emulators[which].first
                onChosen(chosenPkg)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (requestCode == REQ_PICK_COVER_IMAGE) {
                pendingCoverGameId = null
            }
            if (requestCode == REQ_PICK_BG_IMAGE) {
                pendingBackgroundGameId = null
            }
            return
        }
        val uri = data?.data ?: return

        if (requestCode == REQ_PICK_COVER_IMAGE) {
            handleCoverPicked(uri)
            return
        }

        if (requestCode == REQ_PICK_BG_IMAGE) {
            handleBackgroundPicked(uri)
            return
        }

        if (requestCode == REQ_PICK_WALLPAPER) {
            handleWallpaperPicked(uri)
            return
        }

        when (requestCode) {
            REQ_CREATE_BACKUP -> {
                runBackupTo(uri)
                return
            }

            REQ_PICK_BACKUP_FILE -> {
                applyBackupFromUri(uri)
                return
            }
        }

        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            message("Could not persist read permission.")
        }

        when (requestCode) {
            REQ_PICK_ROM_FOLDER -> {
                val folder = PlatformFolder(
                    platform = normalizePlatform(pendingFolderPlatform),
                    treeUri = uri.toString(),
                    emulatorPackage = pendingFolderEmulator
                )
                folders.removeAll { it.treeUri == folder.treeUri }
                folders.add(folder)
                store.saveFolders(folders)
                scanAndImportFolders(listOf(folder), switchToPlatform = folder.platform)
            }

            REQ_PICK_ROM_FILE -> {
                val displayName = RomManager.getDisplayName(this, uri)
                val guessed = guessPlatformFromExtension(displayName)
                val platform = normalizePlatform(
                    if (pendingFilePlatform.isNotBlank()) pendingFilePlatform else guessed ?: "PSP"
                )
                val uriStr = uri.toString()
                if (games.any { it.entryType == EntryType.ROM && it.romUri == uriStr }) {
                    message("Game already in library.")
                    return
                }
                games.add(
                    Game(
                        id = "rom:$uriStr",
                        entryType = EntryType.ROM,
                        packageId = "",
                        title = cleanRomTitle(displayName),
                        platform = platform,
                        romUri = uriStr,
                        emulatorPackage = pendingFileEmulator
                    )
                )
                currentPage = BottomNavTab.LIBRARY
                selectedPlatform = platform
                store.saveGames(games)
                if (isSearchActive) closeSearch() else refreshLibrary()
                message("Added ${cleanRomTitle(displayName)}.")
            }
        }
    }

    private fun handleCoverPicked(uri: Uri) {
        val targetId = pendingCoverGameId
        pendingCoverGameId = null
        val targetGame = targetId?.let { id -> games.firstOrNull { it.id == id } }
        if (targetGame == null) {
            message("Game no longer in library.")
            return
        }

        val previousPath = targetGame.coverPath
        executor.execute {
            val savedPath = CoverManager.saveCover(
                context = this,
                sourceUri = uri,
                gameId = targetGame.id,
                previousPath = previousPath
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (savedPath == null) {
                    message("Unable to load selected image.")
                    return@runOnUiThread
                }
                if (games.none { it.id == targetGame.id }) {
                    CoverManager.deleteCover(this, savedPath)
                    return@runOnUiThread
                }
                targetGame.coverPath = savedPath
                store.saveGames(games)
                refreshLibrary()

                if (activeEditGameId == targetGame.id) {
                    activeEditCoverPreview?.let { renderEditCoverPreview(it, targetGame) }
                    activeEditRemoveCoverBtn?.visibility = View.VISIBLE
                }
                message("Cover updated.")
            }
        }
    }

    private fun rescanAllFolders() {
        if (folders.isEmpty()) {
            message("No ROM folders linked yet.")
            return
        }
        scanAndImportFolders(folders.toList(), switchToPlatform = null)
    }

    private fun scanAndImportFolders(
        targets: List<PlatformFolder>,
        switchToPlatform: String?
    ) {
        val progress = AlertDialog.Builder(this)
            .setTitle("Scanning ROM folders")
            .setMessage("Reading game files…")
            .setCancelable(false)
            .show()

        executor.execute {
            var addedCount = 0
            val errors = mutableListOf<String>()

            targets.forEach { folder ->
                val result = RomManager.scanFolder(
                    this,
                    Uri.parse(folder.treeUri),
                    folder.platform
                )
                if (result.error != null) {
                    errors.add("${folder.platform}: ${result.error}")
                }
                result.roms.forEach { rom ->
                    val exists = games.any { it.entryType == EntryType.ROM && it.romUri == rom.uri }
                    if (!exists) {
                        games.add(
                            Game(
                                id = "rom:${rom.uri}",
                                entryType = EntryType.ROM,
                                packageId = "",
                                title = rom.title,
                                platform = folder.platform,
                                romUri = rom.uri,
                                emulatorPackage = folder.emulatorPackage
                            )
                        )
                        addedCount++
                    }
                }
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (addedCount > 0) {
                    store.saveGames(games)
                    currentPage = BottomNavTab.LIBRARY
                    if (switchToPlatform != null) {
                        selectedPlatform = switchToPlatform
                    }
                    if (isSearchActive) closeSearch() else refreshLibrary()
                }
                val summary = when {
                    errors.isNotEmpty() -> "Added $addedCount. ${errors.first()}"
                    addedCount == 0 -> "No new ROM files found."
                    addedCount == 1 -> "Added 1 game."
                    else -> "Added $addedCount games."
                }
                message(summary)
            }
        }
    }

    private fun renderEditCoverPreview(box: FrameLayout, game: Game) {
        box.removeAllViews()
        box.tag = game.id
        applyRoundedOutline(box, 5)
        box.background = buildCaseBackground(5)
        box.foreground = ui.rounded(Color.TRANSPARENT, 5, UiColors.border, 1)

        val fallbackHolder = FrameLayout(this).apply {
            addView(
                buildFallbackVisual(game, ui.dp(34), 10f),
                FrameLayout.LayoutParams(ui.dp(34), ui.dp(34), Gravity.CENTER)
            )
        }

        val coverPath = game.coverPath
        val cached = if (coverPath.isNotBlank()) CoverManager.getCachedBitmap(coverPath) else null
        if (cached != null) {
            box.addView(
                ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(cached)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        } else {
            box.addView(
                fallbackHolder,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            if (coverPath.isNotBlank()) {
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    visibility = View.GONE
                    tag = coverPath
                }
                box.addView(
                    img,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                CoverManager.loadBitmapAsync(this, coverPath, executor) { bitmap ->
                    if (isFinishing || isDestroyed) return@loadBitmapAsync
                    if (box.tag == game.id && img.tag == coverPath && bitmap != null) {
                        img.setImageBitmap(bitmap)
                        img.visibility = View.VISIBLE
                        fallbackHolder.visibility = View.GONE
                    }
                }
            }
        }
        box.addView(buildSpineView(4))
    }

    private fun renderEditBgPreview(box: FrameLayout, game: Game) {
        box.removeAllViews()
        box.tag = game.id
        applyRoundedOutline(box, 6)
        box.background = buildCaseBackground(6)
        box.foreground = ui.rounded(Color.TRANSPARENT, 6, UiColors.border, 1)

        val bgPath = game.backgroundPath
        if (bgPath.isBlank()) {
            box.addView(
                ui.label("No background", 10f, UiColors.secondary).apply {
                    gravity = Gravity.CENTER
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            return
        }

        val cached = CoverManager.getCachedBitmap(bgPath)
        if (cached != null) {
            box.addView(
                ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(cached)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            return
        }

        box.addView(
            ui.label("Loading…", 10f, UiColors.secondary).apply {
                gravity = Gravity.CENTER
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            tag = bgPath
        }
        box.addView(
            img,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        CoverManager.loadBitmapAsync(this, bgPath, executor) { bitmap ->
            if (isFinishing || isDestroyed) return@loadBitmapAsync
            if (box.tag == game.id && img.tag == bgPath && bitmap != null) {
                img.setImageBitmap(bitmap)
                img.visibility = View.VISIBLE
            }
        }
    }

    /**
     * Pulls a dominant accent color from artwork: averages the pixels
     * weighted by saturation, blends the result toward the GameRack theme
     * accent so it stays on-brand, then clamps brightness into a readable
     * band. Used by the Accent Colors details style.
     */
    private fun extractAccentColor(source: Bitmap): Int {
        val size = 12
        val small = Bitmap.createScaledBitmap(source, size, size, true)
        val pixels = IntArray(size * size)
        small.getPixels(pixels, 0, size, 0, 0, size, size)
        small.recycle()

        var r = 0f
        var g = 0f
        var b = 0f
        var weight = 0f
        val hsv = FloatArray(3)
        pixels.forEach { color ->
            Color.colorToHSV(color, hsv)
            if (hsv[2] < 0.08f) return@forEach
            val pixelWeight = 0.15f + hsv[1] * 1.5f
            r += Color.red(color) * pixelWeight
            g += Color.green(color) * pixelWeight
            b += Color.blue(color) * pixelWeight
            weight += pixelWeight
        }
        if (weight <= 0f) return UiColors.accent

        val blended = blendColors(
            Color.rgb(
                (r / weight).toInt().coerceIn(0, 255),
                (g / weight).toInt().coerceIn(0, 255),
                (b / weight).toInt().coerceIn(0, 255)
            ),
            UiColors.accent,
            0.45f
        )
        Color.colorToHSV(blended, hsv)
        hsv[2] = hsv[2].coerceIn(0.5f, 0.85f)
        return Color.HSVToColor(hsv)
    }

    private fun blendColors(first: Int, second: Int, secondRatio: Float): Int {
        val inv = 1f - secondRatio
        return Color.rgb(
            (Color.red(first) * inv + Color.red(second) * secondRatio).toInt(),
            (Color.green(first) * inv + Color.green(second) * secondRatio).toInt(),
            (Color.blue(first) * inv + Color.blue(second) * secondRatio).toInt()
        )
    }

    private fun textColorOn(background: Int): Int {
        val luminance = 0.299f * Color.red(background) +
            0.587f * Color.green(background) +
            0.114f * Color.blue(background)
        return if (luminance > 150f) UiColors.background else Color.WHITE
    }

    /**
     * Lightweight blur for backdrop artwork: downsamples the bitmap and
     * scales it back up with bilinear filtering. Cheap on low-end phones
     * and keeps the focus on the sharp game case in front of it. Returns a
     * half-size bitmap since it sits behind overlays and gets scaled anyway.
     */
    private fun buildBlurredBackdrop(source: Bitmap): Bitmap {
        val smallHeight = (source.height / 6).coerceIn(24, 240)
        val ratio = smallHeight.toFloat() / source.height.toFloat()
        val smallWidth = (source.width * ratio).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
        val outWidth = (source.width / 2).coerceAtLeast(1)
        val outHeight = (source.height / 2).coerceAtLeast(1)
        val blurred = Bitmap.createScaledBitmap(small, outWidth, outHeight, true)
        if (blurred !== small) {
            small.recycle()
        }
        return blurred
    }

    private fun openGame(game: Game) {
        val content = ui.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(22), ui.dp(24), ui.dp(22), ui.dp(22))
        }

        val mediaHost = FrameLayout(this).apply {
            tag = game.id
        }

        fun showFallbackMedia() {
            mediaHost.removeAllViews()
            mediaHost.addView(
                buildFallbackVisual(game, ui.dp(88), 18f),
                FrameLayout.LayoutParams(ui.dp(88), ui.dp(88), Gravity.CENTER)
            )
        }

        fun showCoverMedia(bitmap: Bitmap) {
            mediaHost.removeAllViews()
            val caseBox = FrameLayout(this).apply {
                applyRoundedOutline(this, 8)
                background = buildCaseBackground(8)
                foreground = ui.rounded(Color.TRANSPARENT, 8, UiColors.border, 1)
                elevation = ui.dp(10).toFloat()
                addView(
                    ImageView(this@MainActivity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(bitmap)
                    },
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                addView(buildSpineView(7))
            }
            mediaHost.addView(
                caseBox,
                FrameLayout.LayoutParams(ui.dp(120), ui.dp(180), Gravity.CENTER)
            )
        }

        val coverPath = game.coverPath
        val cached = if (coverPath.isNotBlank()) CoverManager.getCachedBitmap(coverPath) else null
        if (cached != null) {
            showCoverMedia(cached)
        } else {
            showFallbackMedia()
            if (coverPath.isNotBlank()) {
                CoverManager.loadBitmapAsync(this, coverPath, executor) { bitmap ->
                    if (isFinishing || isDestroyed) return@loadBitmapAsync
                    if (mediaHost.tag == game.id && mediaHost.isAttachedToWindow && bitmap != null) {
                        showCoverMedia(bitmap)
                    }
                }
            }
        }

        content.addView(
            mediaHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        content.addView(
            ui.label(game.title, 22f, UiColors.primary, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(18), 0, ui.dp(5))
            }
        )

        val subtitle = if (game.entryType == EntryType.ROM) {
            val emuLabel = game.emulatorPackage.takeIf { it.isNotBlank() }
                ?.let { RomManager.getAppLabel(packageManager, it) }
                ?: "Auto emulator"
            "${normalizePlatform(game.platform)} • $emuLabel"
        } else {
            normalizePlatform(game.platform)
        }
        content.addView(ui.label(subtitle, 14f, UiColors.accent))

        lateinit var dialog: AlertDialog

        var playButton: TextView? = null

        val buttons = ui.row().apply {
            setPadding(0, ui.dp(22), 0, ui.dp(22))
        }

        val play = ui.action("▶ Play") {
            dialog.dismiss()
            launchGame(game)
        }.apply {
            background = ui.rounded(UiColors.accent)
            setTextColor(UiColors.background)
        }
        playButton = play

        buttons.addView(play, LinearLayout.LayoutParams(0, ui.dp(50), 1f))
        buttons.addView(
            ui.action(if (game.favorite) "♥" else "♡") {
                game.favorite = !game.favorite
                store.saveGames(games)
                refreshLibrary()
                dialog.dismiss()
                openGame(game)
            }.apply {
                textSize = 25f
                contentDescription = "Toggle favorite"
            }
        )
        buttons.addView(
            ui.action("⚙") {
                dialog.dismiss()
                editGame(game)
            }.apply {
                textSize = 23f
                contentDescription = "Edit game"
            }
        )

        content.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        content.addView(
            ui.label("Description", 16f, UiColors.primary, true).apply {
                gravity = Gravity.START
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val desc = game.description.ifBlank {
            "No description yet. Tap the settings button to add one."
        }
        content.addView(
            ui.label(desc, 15f, UiColors.secondary).apply {
                setPadding(0, ui.dp(10), 0, ui.dp(12))
                setLineSpacing(ui.dp(3).toFloat(), 1f)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        if (game.backgroundPath.isNotBlank()) {
            // Full-window backdrop: the chosen artwork fills the whole details
            // dialog behind the case, buttons and description. How it is
            // treated depends on the details style picked in Settings.
            val root = FrameLayout(this).apply {
                applyRoundedOutline(this, 22)
                clipToOutline = true
                setBackgroundColor(UiColors.cardGradBot)
            }

            val backdropImage = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            root.addView(
                backdropImage,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            val scrimView = View(this)
            root.addView(
                scrimView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            val glossView = View(this)
            root.addView(
                glossView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            fun applyStaticLayers() {
                glossView.background = when (detailsStyle) {
                    DETAILS_STYLE_GLOSS -> GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(
                            Color.argb(70, 255, 255, 255),
                            Color.argb(12, 255, 255, 255),
                            Color.argb(0, 255, 255, 255),
                            Color.argb(24, 255, 255, 255)
                        )
                    )

                    else -> GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(
                            Color.argb(26, 255, 255, 255),
                            Color.argb(0, 255, 255, 255)
                        )
                    )
                }

                if (detailsStyle != DETAILS_STYLE_ACCENT) {
                    scrimView.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        if (detailsStyle == DETAILS_STYLE_GLOSS) {
                            intArrayOf(
                                Color.argb(110, 18, 22, 19),
                                Color.argb(225, 18, 22, 19)
                            )
                        } else {
                            intArrayOf(
                                Color.argb(95, 18, 22, 19),
                                Color.argb(235, 18, 22, 19)
                            )
                        }
                    )
                } else {
                    // Accent style paints the scrim when the artwork loads.
                    scrimView.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(
                            Color.argb(95, 18, 22, 19),
                            Color.argb(235, 18, 22, 19)
                        )
                    )
                }
            }
            applyStaticLayers()

            val scroll = ScrollView(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                addView(content)
            }
            root.addView(
                scroll,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            fun applyBackdrop(bitmap: Bitmap) {
                backdropImage.setImageBitmap(
                    if (detailsStyle == DETAILS_STYLE_GLOSS) {
                        bitmap
                    } else {
                        buildBlurredBackdrop(bitmap)
                    }
                )
                backdropImage.visibility = View.VISIBLE

                if (detailsStyle == DETAILS_STYLE_ACCENT) {
                    val accent = extractAccentColor(bitmap)
                    scrimView.background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(
                            Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.argb(228, Color.red(accent), Color.green(accent), Color.blue(accent))
                        )
                    )
                    playButton?.let { btn ->
                        btn.background = ui.rounded(accent, 10)
                        btn.setTextColor(textColorOn(accent))
                    }
                }
            }

            val backdropPath = game.backgroundPath
            val backdropCached = CoverManager.getCachedBitmap(backdropPath)
            if (backdropCached != null) {
                applyBackdrop(backdropCached)
            } else {
                CoverManager.loadBitmapAsync(this, backdropPath, executor) { bitmap ->
                    if (isFinishing || isDestroyed) return@loadBitmapAsync
                    if (bitmap != null && !isFinishing && !isDestroyed) {
                        applyBackdrop(bitmap)
                    }
                }
            }

            dialog = AlertDialog.Builder(this)
                .setView(root)
                .setNegativeButton("Close", null)
                .create()
            dialog.show()
            dialog.window?.setBackgroundDrawable(ui.rounded(Color.TRANSPARENT, 22))
        } else {
            val scroll = ScrollView(this).apply { addView(content) }
            dialog = AlertDialog.Builder(this)
                .setView(scroll)
                .setNegativeButton("Close", null)
                .create()
            dialog.show()
            dialog.window?.setBackgroundDrawable(ui.rounded(UiColors.surface, 22))
        }
    }

    private fun launchGame(game: Game) {
        if (game.entryType == EntryType.ROM) {
            when (RomManager.launchRom(this, game)) {
                LaunchResult.DIRECT -> Unit
                LaunchResult.EMULATOR_MENU ->
                    message("Direct boot rejected; opened emulator menu.")
                LaunchResult.EMULATOR_MISSING ->
                    message("Emulator not installed or not selected. Edit game to pick one.")
                LaunchResult.PERMISSION_LOST ->
                    message("ROM read permission lost. Re-add the file or folder.")
                LaunchResult.FAILED ->
                    message("Unable to launch ROM.")
            }
            return
        }

        val intent = packageManager.getLaunchIntentForPackage(game.packageId)
        if (intent == null) {
            message("This application is unavailable.")
            return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            message("Unable to launch this application.")
        }
    }

    private fun showCustomPlatformDialog(
        initial: String,
        onChosen: (String) -> Unit
    ) {
        val wrapper = ui.column().apply {
            setPadding(ui.dp(22), ui.dp(10), ui.dp(22), ui.dp(4))
        }
        val input = EditText(this).apply {
            hint = "e.g. PS3, Arcade, J2ME"
            if (!initial.equals("Android", ignoreCase = true)) {
                setText(initial)
                setSelection(text.length)
            }
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(MAX_CUSTOM_PLATFORM_LENGTH))
        }
        wrapper.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Custom platform")
            .setView(wrapper)
            .setPositiveButton("Use") { _, _ ->
                onChosen(normalizePlatform(input.text.toString()))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun editGame(game: Game) {
        val content = ui.column().apply {
            setPadding(ui.dp(22), ui.dp(12), ui.dp(22), ui.dp(8))
        }

        val titleInput = EditText(this).apply {
            setText(game.title)
            hint = "Game title"
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            isSingleLine = true
        }

        val coverSection = ui.row().apply {
            setPadding(0, ui.dp(4), 0, ui.dp(4))
        }

        val coverPreview = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(56), ui.dp(84)).apply {
                marginEnd = ui.dp(14)
            }
        }
        renderEditCoverPreview(coverPreview, game)

        val coverActions = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val autoFetchBtn = ui.label("Auto-fetch online", 13f, UiColors.background, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(UiColors.accent, 8)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            setOnClickListener {
                startAutoFetchDialog(game, titleInput.text.toString().trim())
            }
        }

        val chooseCoverBtn = ui.label("Choose cover (manual)", 13f, UiColors.accent, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(UiColors.muted, 8, UiColors.border, 1)
            setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
            setOnClickListener { startCoverPicker(game) }
        }

        val removeCoverBtn = ui.label("Remove cover", 13f, UiColors.secondary, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(UiColors.surface, 8, UiColors.border, 1)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            visibility = if (game.coverPath.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener {
                CoverManager.deleteCover(this@MainActivity, game.coverPath)
                game.coverPath = ""
                store.saveGames(games)
                refreshLibrary()
                renderEditCoverPreview(coverPreview, game)
                visibility = View.GONE
                message("Cover removed.")
            }
        }

        coverActions.addView(
            autoFetchBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        coverActions.addView(
            chooseCoverBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ui.dp(6)
            }
        )
        coverActions.addView(
            removeCoverBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ui.dp(6)
            }
        )
        coverActions.addView(
            ui.label("Auto-fetch updates cover & description. Manual uses 2:3 crop.", 11f, UiColors.secondary).apply {
                setPadding(0, ui.dp(6), 0, 0)
            }
        )

        coverSection.addView(coverPreview)
        coverSection.addView(coverActions)

        val bgSection = ui.row().apply {
            setPadding(0, ui.dp(6), 0, ui.dp(4))
        }

        val bgPreview = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(96), ui.dp(60)).apply {
                marginEnd = ui.dp(14)
            }
        }
        renderEditBgPreview(bgPreview, game)

        val bgActions = ui.column().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val chooseBgBtn = ui.label("Choose background image", 13f, UiColors.accent, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(UiColors.muted, 8, UiColors.border, 1)
            setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
            setOnClickListener { startBackgroundPicker(game) }
        }

        val removeBgBtn = ui.label("Remove background", 13f, UiColors.secondary, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(UiColors.surface, 8, UiColors.border, 1)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            visibility = if (game.backgroundPath.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener {
                CoverManager.deleteCover(this@MainActivity, game.backgroundPath)
                game.backgroundPath = ""
                store.saveGames(games)
                renderEditBgPreview(bgPreview, game)
                visibility = View.GONE
                message("Background removed.")
            }
        }

        bgActions.addView(
            chooseBgBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        bgActions.addView(
            removeBgBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ui.dp(6)
            }
        )
        bgSection.addView(bgPreview)
        bgSection.addView(bgActions)

        var chosenPlatform = normalizePlatform(game.platform)
        var chosenEmulator = game.emulatorPackage

        val platformPicker = ui.label("Platform: $chosenPlatform", 14f, UiColors.primary, true).apply {
            background = ui.rounded(UiColors.muted, 10)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            setOnClickListener {
                pickPlatform(
                    "Select platform",
                    chosenPlatform,
                    includeAndroid = game.entryType == EntryType.APP
                ) { picked ->
                    chosenPlatform = picked
                    this@apply.text = "Platform: $chosenPlatform"
                }
            }
        }

        val descriptionInput = EditText(this).apply {
            setText(game.description)
            hint = "Write a game description…"
            setTextColor(UiColors.primary)
            setHintTextColor(UiColors.secondary)
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP
        }

        content.addView(ui.label("Cover artwork", 13f, UiColors.accent))
        content.addView(coverSection)
        content.addView(
            ui.label("Background artwork", 13f, UiColors.accent).apply {
                setPadding(0, ui.dp(14), 0, 0)
            }
        )
        content.addView(bgSection)
        content.addView(
            ui.label(
                "Shown as a blurred backdrop on the details page. JPG & PNG supported, auto-resized.",
                11f,
                UiColors.secondary
            ).apply {
                setPadding(0, ui.dp(6), 0, 0)
            }
        )
        content.addView(
            ui.label("Game title", 13f, UiColors.accent).apply {
                setPadding(0, ui.dp(14), 0, 0)
            }
        )
        content.addView(titleInput)
        content.addView(
            ui.label("Platform", 13f, UiColors.accent).apply {
                setPadding(0, ui.dp(14), 0, ui.dp(6))
            }
        )
        content.addView(platformPicker)

        if (game.entryType == EntryType.ROM) {
            val emuText = chosenEmulator.takeIf { it.isNotBlank() }
                ?.let { RomManager.getAppLabel(packageManager, it) }
                ?: "Auto emulator"
            val emulatorPicker = ui.label("Emulator: $emuText", 14f, UiColors.primary, true).apply {
                background = ui.rounded(UiColors.muted, 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                setOnClickListener {
                    pickEmulator(chosenPlatform, chosenEmulator) { pkg ->
                        chosenEmulator = pkg
                        val name = pkg.takeIf { it.isNotBlank() }
                            ?.let { RomManager.getAppLabel(packageManager, it) }
                            ?: "Auto emulator"
                        this@apply.text = "Emulator: $name"
                    }
                }
            }
            content.addView(
                ui.label("Emulator", 13f, UiColors.accent).apply {
                    setPadding(0, ui.dp(14), 0, ui.dp(6))
                }
            )
            content.addView(emulatorPicker)
        }

        content.addView(
            ui.label("Description", 13f, UiColors.accent).apply {
                setPadding(0, ui.dp(16), 0, ui.dp(4))
            }
        )
        content.addView(descriptionInput)

        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit game")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                game.title = titleInput.text.toString().trim().ifBlank { game.title }
                game.platform = normalizePlatform(chosenPlatform)
                if (game.entryType == EntryType.ROM) {
                    game.emulatorPackage = chosenEmulator
                }
                game.description = descriptionInput.text.toString().trim()
                store.saveGames(games)
                refreshLibrary()
            }
            .setNeutralButton("Remove") { _, _ -> confirmRemove(game) }
            .setNegativeButton("Cancel", null)
            .create()

        activeEditGameId = game.id
        activeEditDialog = dialog
        activeEditCoverPreview = coverPreview
        activeEditRemoveCoverBtn = removeCoverBtn
        activeEditBgPreview = bgPreview
        activeEditRemoveBgBtn = removeBgBtn
        activeEditDescriptionInput = descriptionInput

        dialog.setOnDismissListener {
            if (activeEditDialog === dialog) {
                activeEditDialog = null
                activeEditCoverPreview = null
                activeEditRemoveCoverBtn = null
                activeEditBgPreview = null
                activeEditRemoveBgBtn = null
                activeEditDescriptionInput = null
                activeEditGameId = null
            }
        }

        dialog.show()
    }

    private fun confirmRemove(game: Game) {
        val note = if (game.entryType == EntryType.ROM) {
            "The ROM file on storage will not be deleted."
        } else {
            "The installed application will not be uninstalled."
        }
        AlertDialog.Builder(this)
            .setTitle("Remove game?")
            .setMessage("Remove ${game.title} from GameRack?\n\n$note")
            .setPositiveButton("Remove") { _, _ ->
                CoverManager.deleteCover(this, game.coverPath)
                CoverManager.deleteCover(this, game.backgroundPath)
                games.remove(game)
                store.saveGames(games)
                refreshLibrary()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDetailsStyleDialog() {
        var dialog: AlertDialog? = null

        val container = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(6))
        }

        DETAILS_STYLE_LABELS.forEachIndexed { index, label ->
            val selected = index == detailsStyle
            val card = ui.column().apply {
                setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
                background = if (selected) {
                    ui.selectableRounded(UiColors.muted, 12, UiColors.accent, 2)
                } else {
                    ui.selectableRounded(UiColors.surface, 12, UiColors.border, 1)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog?.dismiss()
                    detailsStyle = index
                    store.saveDetailsStyle(index)
                    renderSettingsContent()
                    message("Details style: $label")
                }
            }
            card.addView(
                ui.label(label, 15f, if (selected) UiColors.accent else UiColors.primary, true)
            )
            card.addView(
                ui.label(DETAILS_STYLE_DESCRIPTIONS[index], 12f, UiColors.secondary).apply {
                    setPadding(0, ui.dp(4), 0, 0)
                }
            )
            container.addView(
                card,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (index == 0) 0 else ui.dp(10)
                }
            )
        }

        dialog = AlertDialog.Builder(this)
            .setTitle("Game details style")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startBackup() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = BackupManager.MIME_TYPE
            putExtra(Intent.EXTRA_TITLE, BackupManager.suggestedFileName())
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CREATE_BACKUP)
        } catch (_: Exception) {
            message("File picker unavailable.")
        }
    }

    private fun runBackupTo(destination: Uri) {
        val gamesSnapshot = games.toList()
        val foldersSnapshot = folders.toList()

        val progress = AlertDialog.Builder(this)
            .setTitle("Creating backup")
            .setMessage("Packing library and covers…")
            .setCancelable(false)
            .show()

        executor.execute {
            val result = BackupManager.createBackup(
                context = this,
                games = gamesSnapshot,
                folders = foldersSnapshot,
                sortMode = sortMode,
                gridColumns = gridColumns,
                wallpaperPath = store.loadWallpaper(),
                destination = destination
            )

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                result.fold(
                    onSuccess = { stats ->
                        val parts = mutableListOf("${stats.gameCount} games")
                        if (stats.coverCount > 0) parts.add("${stats.coverCount} covers")
                        if (stats.backgroundCount > 0) parts.add("${stats.backgroundCount} backgrounds")
                        message("Backup saved: ${parts.joinToString(", ")}.")
                    },
                    onFailure = { error ->
                        message("Backup failed: ${error.message ?: "unknown error"}")
                    }
                )
            }
        }
    }

    private fun startRestoreFlow() {
        var dialog: AlertDialog? = null

        fun choose(replace: Boolean) {
            dialog?.dismiss()
            pendingRestoreReplace = replace
            launchBackupPicker()
        }

        val container = ui.column().apply {
            setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(6))
        }

        container.addView(
            ui.label(
                "Pick how the backup should be applied.",
                13f,
                UiColors.secondary
            ).apply {
                setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(10))
            }
        )

        container.addView(
            restoreOptionCard(
                title = "Replace current library",
                subtitle = "Clears this library first, then loads the backup.",
                badge = "Recommended",
                onChosen = { choose(true) }
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ui.dp(6)
            }
        )

        container.addView(
            restoreOptionCard(
                title = "Merge into current library",
                subtitle = "Keeps your current games and adds everything from the backup that is missing.",
                badge = null,
                onChosen = { choose(false) }
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ui.dp(10)
            }
        )

        container.addView(
            ui.label(
                "Covers and settings are restored with both options.",
                11f,
                UiColors.secondary
            ).apply {
                setPadding(ui.dp(2), ui.dp(12), ui.dp(2), 0)
            }
        )

        dialog = AlertDialog.Builder(this)
            .setTitle("Restore from backup")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .create()
        dialog?.show()
    }

    private fun restoreOptionCard(
        title: String,
        subtitle: String,
        badge: String?,
        onChosen: () -> Unit
    ): LinearLayout {
        val card = ui.column().apply {
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            background = ui.selectableRounded(UiColors.surface, 12, UiColors.border, 1)
            isClickable = true
            isFocusable = true
            setOnClickListener { onChosen() }
        }

        val titleRow = ui.row()
        titleRow.addView(
            ui.label(title, 15f, UiColors.primary, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (badge != null) {
            titleRow.addView(
                ui.label(badge, 10f, UiColors.accent, true).apply {
                    background = ui.rounded(UiColors.muted, 6, UiColors.border, 1)
                    setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3))
                }
            )
        }
        card.addView(titleRow)
        card.addView(
            ui.label(subtitle, 12f, UiColors.secondary).apply {
                setPadding(0, ui.dp(4), 0, 0)
            }
        )
        return card
    }

    private fun launchBackupPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "application/zip",
                    "application/octet-stream",
                    "application/x-zip-compressed"
                )
            )
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_BACKUP_FILE)
        } catch (_: Exception) {
            message("File picker unavailable.")
        }
    }

    private fun applyBackupFromUri(uri: Uri) {
        val replace = pendingRestoreReplace
        val progress = AlertDialog.Builder(this)
            .setTitle("Restoring backup")
            .setMessage(
                if (replace) "Replacing library with backup…" else "Merging backup into library…"
            )
            .setCancelable(false)
            .show()

        executor.execute {
            val result = BackupManager.restoreBackup(this, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                when (result) {
                    is BackupManager.RestoreResult.Failure -> message(result.reason)
                    is BackupManager.RestoreResult.Success ->
                        applyRestoredBackup(result.backup, replace)
                }
            }
        }
    }

    private fun applyRestoredBackup(data: BackupManager.RestoredBackup, replace: Boolean) {
        if (replace) {
            val keepCovers = data.games
                .map { it.coverPath }
                .filter { it.isNotBlank() }
                .toSet()
            val keepBackgrounds = data.games
                .map { it.backgroundPath }
                .filter { it.isNotBlank() }
                .toSet()
            games.forEach { game ->
                if (game.coverPath.isNotBlank() && game.coverPath !in keepCovers) {
                    CoverManager.deleteCover(this, game.coverPath)
                }
                if (game.backgroundPath.isNotBlank() && game.backgroundPath !in keepBackgrounds) {
                    CoverManager.deleteCover(this, game.backgroundPath)
                }
            }
            games.clear()
            folders.clear()
        }

        data.games.forEach { restored ->
            if (games.none { it.id == restored.id }) {
                games.add(restored)
            }
        }
        data.folders.forEach { folder ->
            if (folders.none { it.treeUri == folder.treeUri }) {
                folders.add(folder)
            }
        }

        data.folders.forEach { folder ->
            try {
                contentResolver.takePersistableUriPermission(
                    Uri.parse(folder.treeUri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                data.warnings.add("Re-link the ${folder.platform} folder to refresh access.")
            }
        }

        sortMode = data.sortMode
        gridColumns = data.gridColumns
        store.saveGames(games)
        store.saveFolders(folders)
        store.saveSortMode(sortMode)
        store.saveGridColumns(gridColumns)
        grid.numColumns = gridColumns
        grid.requestLayout()
        adapter.notifyDataSetChanged()

        CoverManager.clearCaches()
        if (data.wallpaperPath.isNotBlank()) {
            store.saveWallpaper(data.wallpaperPath)
        }
        applyLibraryWallpaper()
        currentPage = BottomNavTab.LIBRARY
        showLibraryPage()

        val summary = StringBuilder("Restored ").append(data.games.size)
            .append(" games from backup")
        if (data.restoredCovers > 0) {
            summary.append(", ").append(data.restoredCovers).append(" covers")
        }
        summary.append(".")
        if (data.warnings.isNotEmpty()) {
            summary.append("\n\n")
            summary.append(data.warnings.distinct().take(3).joinToString("\n"))
        }
        message(summary.toString())
    }

    private fun message(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        activeEditDialog?.dismiss()
        activeEditDialog = null
        activeEditCoverPreview = null
        activeEditRemoveCoverBtn = null
        activeEditBgPreview = null
        activeEditRemoveBgBtn = null
        activeEditDescriptionInput = null
        activeEditGameId = null
        unregisterSearchBackCallback()
        executor.shutdownNow()
        super.onDestroy()
    }
}
