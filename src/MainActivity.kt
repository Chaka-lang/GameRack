package com.gamerack.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
    }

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
    private lateinit var libraryButton: TextView
    private lateinit var favoriteButton: TextView
    private lateinit var adapter: GameAdapter

    private val tabLabels = mutableMapOf<String, TextView>()
    private val tabIndicators = mutableMapOf<String, View>()
    private var renderedTabs: List<String> = emptyList()

    private val executor = Executors.newSingleThreadExecutor()

    private var favoritesOnly = false
    private var selectedPlatform = "Android"
    private var searchQuery = ""
    private var isSearchActive = false
    private var sortMode = SortMode.NAME_ASC
    private var gridColumns = 3
    private var backCallback: Any? = null

    private var pendingFolderPlatform = "PSP"
    private var pendingFolderEmulator = ""
    private var pendingFilePlatform = "PSP"
    private var pendingFileEmulator = ""

    private val games = mutableListOf<Game>()
    private val visibleGames = mutableListOf<Game>()
    private val folders = mutableListOf<PlatformFolder>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ui = UiKit(this)
        store = LibraryStore(this)
        sortMode = store.loadSortMode()
        gridColumns = store.loadGridColumns()

        if (savedInstanceState != null) {
            selectedPlatform = savedInstanceState.getString("selected_platform") ?: "Android"
            favoritesOnly = savedInstanceState.getBoolean("favorites_only", false)
            pendingFolderPlatform = savedInstanceState.getString("pending_folder_platform") ?: "PSP"
            pendingFolderEmulator = savedInstanceState.getString("pending_folder_emulator") ?: ""
            pendingFilePlatform = savedInstanceState.getString("pending_file_platform") ?: "PSP"
            pendingFileEmulator = savedInstanceState.getString("pending_file_emulator") ?: ""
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
        refreshLibrary()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("selected_platform", selectedPlatform)
        outState.putBoolean("favorites_only", favoritesOnly)
        outState.putString("pending_folder_platform", pendingFolderPlatform)
        outState.putString("pending_folder_emulator", pendingFolderEmulator)
        outState.putString("pending_file_platform", pendingFilePlatform)
        outState.putString("pending_file_emulator", pendingFileEmulator)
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

    private fun createInterface() {
        val root = ui.column().apply {
            setBackgroundColor(UiColors.background)
        }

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

        val searchLeadIcon = ImageView(this).apply {
            setImageDrawable(VectorGlyphDrawable(HeaderIcon.SEARCH, UiColors.secondary))
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = ui.dp(5)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(ui.dp(26), ui.dp(26))
        }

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

        val platformBar = ui.row().apply {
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

        val metaRow = ui.row().apply {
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
        root.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val bottom = ui.row().apply {
            setBackgroundColor(UiColors.surface)
            setPadding(ui.dp(4), ui.dp(5), ui.dp(4), ui.dp(5))
        }

        libraryButton = ui.action("Library") {
            favoritesOnly = false
            refreshLibrary()
        }
        favoriteButton = ui.action("Favorites") {
            favoritesOnly = true
            refreshLibrary()
        }
        val settingsButton = ui.action("Settings") {
            openSettings()
        }

        listOf(libraryButton, favoriteButton, settingsButton).forEach {
            bottom.addView(
                it,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        root.addView(bottom)
        setContentView(root)
        root.requestApplyInsets()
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

        val filtered = games.withIndex().filter { (_, game) ->
            val matchesFavorite = !favoritesOnly || game.favorite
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

            favoritesOnly && selectedPlatform != "All" ->
                "No favorite $selectedPlatform games yet."

            favoritesOnly ->
                "No favorites yet.\n\nFavorite a game to see it here."

            selectedPlatform != "All" ->
                "No $selectedPlatform games yet.\n\nTap + to add ROMs."

            else ->
                "Your rack is empty.\n\nTap + to add Android games or ROM folders."
        }

        empty.visibility = if (count == 0) View.VISIBLE else View.GONE
        libraryButton.setTextColor(if (!favoritesOnly) UiColors.accent else UiColors.secondary)
        favoriteButton.setTextColor(if (favoritesOnly) UiColors.accent else UiColors.secondary)
        adapter.notifyDataSetChanged()
    }

    inner class GameAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleGames.size
        override fun getItem(position: Int): Game = visibleGames[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val game = getItem(position)
            val card = (convertView as? FrameLayout) ?: FrameLayout(this@MainActivity)
            card.removeAllViews()

            val spacingTotal = ui.dp(11) * (gridColumns - 1)
            val available = parent.width - parent.paddingLeft - parent.paddingRight - spacingTotal
            val width = if (available > 0) available / gridColumns else ui.dp(105)

            card.layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (width * 1.5f).toInt()
            )

            card.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(UiColors.cardGradTop, UiColors.cardGradMid, UiColors.cardGradBot)
            ).apply {
                cornerRadius = ui.dp(6).toFloat()
                setStroke(ui.dp(1), UiColors.border)
            }

            val center = ui.column().apply {
                gravity = Gravity.CENTER
                val pad = if (gridColumns >= 4) ui.dp(6) else ui.dp(8)
                setPadding(pad + ui.dp(2), pad, pad, pad)
            }

            val iconSize = (width * 0.48f).toInt()
            if (game.entryType == EntryType.ROM) {
                val badge = ui.label(
                    normalizePlatform(game.platform),
                    if (gridColumns >= 4) 10f else 12f,
                    UiColors.accent,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    background = ui.rounded(UiColors.muted, 10, UiColors.border, 1)
                    setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4))
                }
                center.addView(badge, LinearLayout.LayoutParams(iconSize, iconSize))
            } else {
                val icon = ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    try {
                        setImageDrawable(packageManager.getApplicationIcon(game.packageId))
                    } catch (_: Exception) {
                        setImageResource(android.R.drawable.ic_menu_help)
                    }
                }
                center.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
            }

            center.addView(
                ui.label(
                    game.title,
                    if (gridColumns >= 4) 10f else 11f,
                    UiColors.primary,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(if (gridColumns >= 4) 7 else 10), 0, 0)
                }
            )

            card.addView(
                center,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            val spine = View(this@MainActivity).apply { setBackgroundColor(UiColors.spine) }
            card.addView(
                spine,
                FrameLayout.LayoutParams(
                    ui.dp(4),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.START
                )
            )

            if (game.favorite) {
                val heartSize = if (gridColumns >= 4) ui.dp(22) else ui.dp(28)
                val heart = ui.label(
                    "♥",
                    if (gridColumns >= 4) 13f else 17f,
                    UiColors.accent
                ).apply {
                    gravity = Gravity.CENTER
                    background = ui.rounded(UiColors.background, 20)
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
                favoritesOnly = false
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
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return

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
                favoritesOnly = false
                selectedPlatform = platform
                store.saveGames(games)
                if (isSearchActive) closeSearch() else refreshLibrary()
                message("Added ${cleanRomTitle(displayName)}.")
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
                    favoritesOnly = false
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

    private fun openGame(game: Game) {
        val content = ui.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(22), ui.dp(20), ui.dp(22), ui.dp(22))
        }

        if (game.entryType == EntryType.ROM) {
            val badge = ui.label(normalizePlatform(game.platform), 18f, UiColors.accent, true).apply {
                gravity = Gravity.CENTER
                background = ui.rounded(UiColors.muted, 16, UiColors.border, 1)
            }
            content.addView(badge, LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)))
        } else {
            val icon = ImageView(this).apply {
                try {
                    setImageDrawable(packageManager.getApplicationIcon(game.packageId))
                } catch (_: Exception) {
                    setImageResource(android.R.drawable.ic_menu_help)
                }
            }
            content.addView(icon, LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)))
        }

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

        val scroll = ScrollView(this).apply { addView(content) }
        dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawable(ui.rounded(UiColors.surface, 22))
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

        content.addView(ui.label("Game title", 13f, UiColors.accent))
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
        AlertDialog.Builder(this)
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
            .show()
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
                games.remove(game)
                store.saveGames(games)
                refreshLibrary()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openSettings() {
        val activePlatforms = computeActiveTabs()
            .filter { it != "All" }
            .joinToString(", ")

        val romCount = games.count { it.entryType == EntryType.ROM }
        val appCount = games.size - romCount

        AlertDialog.Builder(this)
            .setTitle("GameRack")
            .setMessage(
                "Version 0.1.0 Alpha\n" +
                    "Development Build 01\n\n" +
                    "Theme: Dark Forest\n" +
                    "Layout: Physical Case Grid\n" +
                    "Columns: $gridColumns\n" +
                    "Sort: ${sortMode.label}\n" +
                    "Platforms: $activePlatforms\n" +
                    "ROM folders: ${folders.size}\n\n" +
                    "Games: ${games.size} ($appCount apps, $romCount ROMs)\n" +
                    "Favorites: ${games.count { it.favorite }}"
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun message(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        unregisterSearchBackCallback()
        executor.shutdownNow()
        super.onDestroy()
    }
}
