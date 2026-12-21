package com.gamerack.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val background = Color.parseColor("#121613")
    private val surface = Color.parseColor("#1B211D")
    private val accent = Color.parseColor("#9ACB9E")
    private val primary = Color.parseColor("#F0F3EF")
    private val secondary = Color.parseColor("#959F97")
    private val muted = Color.parseColor("#28332B")

    private val maxCustomPlatformLength = 16

    private val knownPlatformOrder = listOf(
        "Android", "NDS", "3DS", "GBA", "GBC", "GB",
        "PSP", "PS1", "PS2", "PS Vita",
        "Switch", "Wii", "GameCube", "N64", "SNES",
        "Dreamcast", "PC"
    )

    private val platformAliases = mapOf(
        "android" to "Android",
        "native android" to "Android",
        "ds" to "NDS",
        "nds" to "NDS",
        "nintendo ds" to "NDS",
        "3ds" to "3DS",
        "nintendo 3ds" to "3DS",
        "gba" to "GBA",
        "gbc" to "GBC",
        "gb" to "GB",
        "psp" to "PSP",
        "ps1" to "PS1",
        "psx" to "PS1",
        "psone" to "PS1",
        "ps2" to "PS2",
        "vita" to "PS Vita",
        "psvita" to "PS Vita",
        "ps vita" to "PS Vita",
        "switch" to "Switch",
        "nsw" to "Switch",
        "nintendo switch" to "Switch",
        "wii" to "Wii",
        "gc" to "GameCube",
        "gamecube" to "GameCube",
        "n64" to "N64",
        "snes" to "SNES",
        "sfc" to "SNES",
        "dreamcast" to "Dreamcast",
        "dc" to "Dreamcast",
        "pc" to "PC",
        "windows" to "PC",
        "winlator" to "PC"
    )

    private lateinit var prefs: SharedPreferences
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

    private val games = mutableListOf<Game>()
    private val visibleGames = mutableListOf<Game>()

    private enum class SortMode(val id: Int, val label: String) {
        NAME_ASC(1, "Name (A-Z)"),
        NAME_DESC(2, "Name (Z-A)"),
        FAVORITES_FIRST(3, "Favorites First"),
        RECENTLY_ADDED(4, "Recently Added")
    }

    private enum class HeaderIcon {
        SEARCH, ADD, SORT, GRID, CLOSE, CHEVRON_RIGHT
    }

    data class Game(
        val packageId: String,
        var title: String,
        var description: String = "",
        var favorite: Boolean = false,
        var platform: String = "Android"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("gamerack", MODE_PRIVATE)
        sortMode = loadSortMode()
        gridColumns = prefs.getInt("grid_columns", 3).coerceIn(2, 4)

        loadGames()
        createInterface()
        refreshLibrary()
    }

    private fun normalizePlatform(raw: String): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return "Android"
        platformAliases[cleaned.lowercase()]?.let { return it }
        val limited = if (cleaned.length > maxCustomPlatformLength) {
            cleaned.substring(0, maxCustomPlatformLength).trim()
        } else {
            cleaned
        }
        return limited.ifEmpty { "Android" }
    }

    private fun computeActiveTabs(): List<String> {
        val nonAndroid = games
            .map { normalizePlatform(it.platform) }
            .filter { !it.equals("Android", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .sortedWith(
                compareBy<String> { name ->
                    val idx = knownPlatformOrder.indexOfFirst {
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun rounded(
        color: Int,
        radius: Int = 12
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun borderlessRipple(): Drawable? {
        val outValue = TypedValue()
        theme.resolveAttribute(
            android.R.attr.selectableItemBackgroundBorderless,
            outValue,
            true
        )
        return if (outValue.resourceId != 0) {
            getDrawable(outValue.resourceId)
        } else {
            null
        }
    }

    private fun label(
        value: String,
        size: Float,
        color: Int = primary,
        bold: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)

            if (bold) {
                setTypeface(typeface, Typeface.BOLD)
            }
        }
    }

    private fun row(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun column(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
    }

    private fun action(
        title: String,
        click: () -> Unit
    ): TextView {
        return label(title, 15f, accent, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { click() }
        }
    }

    private fun iconButton(
        icon: HeaderIcon,
        description: String,
        tint: Int,
        sizeDp: Int = 38,
        paddingDp: Int = 8,
        click: (View) -> Unit
    ): ImageView {
        return ImageView(this).apply {
            setImageDrawable(VectorGlyphDrawable(icon, tint))
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(paddingDp)
            setPadding(pad, pad, pad, pad)
            background = borderlessRipple()
            contentDescription = description
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { click(it) }
        }
    }

    private class VectorGlyphDrawable(
        private val glyph: HeaderIcon,
        private val color: Int
    ) : Drawable() {

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = this@VectorGlyphDrawable.color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = this@VectorGlyphDrawable.color
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val size = minOf(b.width(), b.height()).toFloat()
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val u = size / 24f

            strokePaint.strokeWidth = 2f * u

            when (glyph) {
                HeaderIcon.SEARCH -> {
                    canvas.drawCircle(
                        cx - 1.5f * u,
                        cy - 1.5f * u,
                        5.5f * u,
                        strokePaint
                    )
                    canvas.drawLine(
                        cx + 2.5f * u, cy + 2.5f * u,
                        cx + 7.5f * u, cy + 7.5f * u,
                        strokePaint
                    )
                }

                HeaderIcon.ADD -> {
                    canvas.drawLine(cx - 7f * u, cy, cx + 7f * u, cy, strokePaint)
                    canvas.drawLine(cx, cy - 7f * u, cx, cy + 7f * u, strokePaint)
                }

                HeaderIcon.CLOSE -> {
                    canvas.drawLine(
                        cx - 6f * u, cy - 6f * u,
                        cx + 6f * u, cy + 6f * u,
                        strokePaint
                    )
                    canvas.drawLine(
                        cx + 6f * u, cy - 6f * u,
                        cx - 6f * u, cy + 6f * u,
                        strokePaint
                    )
                }

                HeaderIcon.SORT -> {
                    val lx = cx - 4f * u
                    canvas.drawLine(lx, cy - 6.5f * u, lx, cy + 6.5f * u, strokePaint)
                    canvas.drawLine(lx - 3f * u, cy + 3.5f * u, lx, cy + 6.5f * u, strokePaint)
                    canvas.drawLine(lx + 3f * u, cy + 3.5f * u, lx, cy + 6.5f * u, strokePaint)

                    val rx = cx + 4f * u
                    canvas.drawLine(rx, cy + 6.5f * u, rx, cy - 6.5f * u, strokePaint)
                    canvas.drawLine(rx - 3f * u, cy - 3.5f * u, rx, cy - 6.5f * u, strokePaint)
                    canvas.drawLine(rx + 3f * u, cy - 3.5f * u, rx, cy - 6.5f * u, strokePaint)
                }

                HeaderIcon.GRID -> {
                    val gap = 1.6f * u
                    val cell = 5.2f * u
                    val r = 1.2f * u
                    val left1 = cx - gap - cell
                    val left2 = cx + gap
                    val top1 = cy - gap - cell
                    val top2 = cy + gap
                    canvas.drawRoundRect(left1, top1, left1 + cell, top1 + cell, r, r, fillPaint)
                    canvas.drawRoundRect(left2, top1, left2 + cell, top1 + cell, r, r, fillPaint)
                    canvas.drawRoundRect(left1, top2, left1 + cell, top2 + cell, r, r, fillPaint)
                    canvas.drawRoundRect(left2, top2, left2 + cell, top2 + cell, r, r, fillPaint)
                }

                HeaderIcon.CHEVRON_RIGHT -> {
                    canvas.drawLine(cx - 2.5f * u, cy - 5f * u, cx + 2.5f * u, cy, strokePaint)
                    canvas.drawLine(cx + 2.5f * u, cy, cx - 2.5f * u, cy + 5f * u, strokePaint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {
            strokePaint.alpha = alpha
            fillPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            strokePaint.colorFilter = colorFilter
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun createInterface() {

        val root = column().apply {
            setBackgroundColor(this@MainActivity.background)
        }

        root.setOnApplyWindowInsetsListener { view, insets ->

            if (Build.VERSION.SDK_INT >= 30) {

                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout()
                )

                view.setPadding(
                    bars.left,
                    bars.top,
                    bars.right,
                    bars.bottom
                )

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

        // Baris 1: Title / inline search + Search button + minimalist Add button
        val header = row().apply {
            minimumHeight = dp(44)
            setPadding(dp(16), dp(6), dp(10), dp(0))
        }

        titleView = label("GameRack", 21f, primary, true)

        header.addView(
            titleView,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        searchContainer = row().apply {
            background = rounded(surface, 10)
            setPadding(dp(6), 0, dp(2), 0)
            visibility = View.GONE
        }

        val searchLeadIcon = ImageView(this).apply {
            setImageDrawable(VectorGlyphDrawable(HeaderIcon.SEARCH, secondary))
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(5)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }

        searchInput = EditText(this).apply {
            hint = "Search games..."
            setTextColor(primary)
            setHintTextColor(secondary)
            textSize = 14f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(4), 0, dp(4), 0)

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {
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
                    hideKeyboard()
                    true
                } else {
                    false
                }
            }
        }

        val closeSearchBtn = iconButton(
            HeaderIcon.CLOSE,
            "Close search",
            secondary,
            sizeDp = 32,
            paddingDp = 8
        ) {
            closeSearch()
        }

        searchContainer.addView(searchLeadIcon)
        searchContainer.addView(
            searchInput,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
            )
        )
        searchContainer.addView(closeSearchBtn)

        header.addView(
            searchContainer,
            LinearLayout.LayoutParams(
                0,
                dp(36),
                1f
            ).apply {
                marginEnd = dp(4)
            }
        )

        searchButton = iconButton(
            HeaderIcon.SEARCH,
            "Search games",
            primary,
            sizeDp = 38,
            paddingDp = 9
        ) {
            openSearch()
        }

        val addButton = iconButton(
            HeaderIcon.ADD,
            "Add game",
            accent,
            sizeDp = 38,
            paddingDp = 8
        ) {
            openAppPicker()
        }

        header.addView(searchButton)
        header.addView(addButton)

        root.addView(header)

        // Baris 2: Dynamic platform tabs (Android default; platform lain muncul saat ada datanya)
        val platformBar = row().apply {
            setPadding(dp(16), dp(2), dp(8), dp(0))
        }

        platformScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(20))
        }

        platformStrip = row()
        platformScroll.addView(platformStrip)

        platformMore = iconButton(
            HeaderIcon.CHEVRON_RIGHT,
            "More platforms",
            secondary,
            sizeDp = 28,
            paddingDp = 6
        ) {
            platformScroll.smoothScrollBy(dp(120), 0)
        }.apply {
            visibility = View.GONE
        }

        platformScroll.setOnScrollChangeListener { _, _, _, _, _ ->
            updatePlatformScrollHint()
        }

        platformScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            platformScroll.post { updatePlatformScrollHint() }
        }

        platformBar.addView(
            platformScroll,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        platformBar.addView(platformMore)

        root.addView(platformBar)

        // Baris 3: Game count + Sort + Grid customization
        val metaRow = row().apply {
            minimumHeight = dp(34)
            setPadding(dp(18), dp(0), dp(10), dp(4))
        }

        counter = label("0 games", 13f, secondary)

        metaRow.addView(
            counter,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        metaRow.addView(
            iconButton(
                HeaderIcon.SORT,
                "Sort games",
                secondary,
                sizeDp = 34,
                paddingDp = 7
            ) { anchor ->
                showSortMenu(anchor)
            }
        )

        metaRow.addView(
            iconButton(
                HeaderIcon.GRID,
                "Grid columns",
                secondary,
                sizeDp = 34,
                paddingDp = 7
            ) { anchor ->
                showGridMenu(anchor)
            }
        )

        root.addView(metaRow)

        val content = FrameLayout(this)

        grid = GridView(this).apply {

            numColumns = gridColumns
            horizontalSpacing = dp(11)
            verticalSpacing = dp(15)

            setPadding(dp(16), dp(4), dp(16), dp(16))

            clipToPadding = false
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
        }

        adapter = GameAdapter()
        grid.adapter = adapter

        grid.setOnItemClickListener { _, _, position, _ ->

            visibleGames.getOrNull(position)?.let {
                openGame(it)
            }
        }

        empty = label("", 16f, secondary).apply {
            gravity = Gravity.CENTER
            setPadding(dp(25), dp(20), dp(25), dp(20))
        }

        content.addView(grid)
        content.addView(empty)

        root.addView(
            content,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val bottom = row().apply {
            setBackgroundColor(surface)
            setPadding(dp(4), dp(5), dp(4), dp(5))
        }

        libraryButton = action("Library") {
            favoritesOnly = false
            refreshLibrary()
        }

        favoriteButton = action("Favorites") {
            favoritesOnly = true
            refreshLibrary()
        }

        val about = action("Settings") {
            openSettings()
        }

        listOf(libraryButton, favoriteButton, about).forEach {
            bottom.addView(
                it,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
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
            val tabView = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(4), dp(2), dp(2))
                setOnClickListener {
                    if (!selectedPlatform.equals(tabName, ignoreCase = true)) {
                        selectedPlatform = tabName
                        updatePlatformTabs()
                        refreshLibrary()
                    }
                }
            }

            val textView = label(tabName, 14f, secondary, false)
            val indicator = View(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
            }

            tabView.addView(textView)
            tabView.addView(
                indicator,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(2)
                ).apply {
                    topMargin = dp(3)
                }
            )

            platformStrip.addView(
                tabView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = if (index == activeTabs.lastIndex) dp(6) else dp(18)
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
                setTextColor(if (selected) primary else secondary)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
            tabIndicators[tabName]?.setBackgroundColor(
                if (selected) accent else Color.TRANSPARENT
            )
        }
    }

    private fun updatePlatformScrollHint() {
        val target = if (platformScroll.canScrollHorizontally(1)) {
            View.VISIBLE
        } else {
            View.GONE
        }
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
        hideKeyboard()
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

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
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
                prefs.edit().putString("sort_mode", sortMode.name).apply()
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
                prefs.edit().putInt("grid_columns", gridColumns).apply()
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
                game.title.contains(query, ignoreCase = true) ||
                game.description.contains(query, ignoreCase = true)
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

        counter.text = if (count == 1) {
            "1 game"
        } else {
            "$count games"
        }

        empty.text = when {
            query.isNotEmpty() ->
                "No games match \"$query\"."

            favoritesOnly && selectedPlatform != "All" ->
                "No favorite $selectedPlatform games yet."

            favoritesOnly ->
                "No favorites yet.\n\nFavorite a game to see it here."

            selectedPlatform != "All" ->
                "No $selectedPlatform games yet.\n\nTap + to add a game or edit a game to change its platform."

            else ->
                "Your rack is empty.\n\nTap + to import your first game."
        }

        empty.visibility = if (count == 0) {
            View.VISIBLE
        } else {
            View.GONE
        }

        libraryButton.setTextColor(
            if (!favoritesOnly) accent else secondary
        )

        favoriteButton.setTextColor(
            if (favoritesOnly) accent else secondary
        )

        adapter.notifyDataSetChanged()
    }

    inner class GameAdapter : BaseAdapter() {

        override fun getCount(): Int {
            return visibleGames.size
        }

        override fun getItem(position: Int): Game {
            return visibleGames[position]
        }

        override fun getItemId(position: Int): Long {
            return position.toLong()
        }

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup
        ): View {

            val game = getItem(position)

            val card = (convertView as? FrameLayout)
                ?: FrameLayout(this@MainActivity)

            card.removeAllViews()

            val spacingTotal = dp(11) * (gridColumns - 1)
            val available = parent.width -
                parent.paddingLeft -
                parent.paddingRight -
                spacingTotal

            val width = if (available > 0) {
                available / gridColumns
            } else {
                dp(105)
            }

            card.layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (width * 1.5f).toInt()
            )

            card.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#35453A"),
                    Color.parseColor("#202B24"),
                    Color.parseColor("#18201B")
                )
            ).apply {

                cornerRadius = dp(6).toFloat()

                setStroke(
                    dp(1),
                    Color.parseColor("#455248")
                )
            }

            val center = column().apply {
                gravity = Gravity.CENTER
                val pad = if (gridColumns >= 4) dp(6) else dp(8)
                setPadding(pad + dp(2), pad, pad, pad)
            }

            val icon = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            try {
                icon.setImageDrawable(
                    packageManager.getApplicationIcon(
                        game.packageId
                    )
                )
            } catch (_: Exception) {
                icon.setImageResource(
                    android.R.drawable.ic_menu_help
                )
            }

            val iconSize = (width * 0.48f).toInt()

            center.addView(
                icon,
                LinearLayout.LayoutParams(
                    iconSize,
                    iconSize
                )
            )

            center.addView(
                label(
                    game.title,
                    if (gridColumns >= 4) 10f else 11f,
                    primary,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(if (gridColumns >= 4) 7 else 10), 0, 0)
                }
            )

            card.addView(
                center,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            val spine = View(this@MainActivity).apply {
                setBackgroundColor(
                    Color.parseColor("#40000000")
                )
            }

            card.addView(
                spine,
                FrameLayout.LayoutParams(
                    dp(4),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.START
                )
            )

            if (game.favorite) {

                val heartSize = if (gridColumns >= 4) dp(22) else dp(28)
                val heart = label(
                    "♥",
                    if (gridColumns >= 4) 13f else 17f,
                    accent
                ).apply {
                    gravity = Gravity.CENTER
                    background = rounded(this@MainActivity.background, 20)
                }

                card.addView(
                    heart,
                    FrameLayout.LayoutParams(
                        heartSize,
                        heartSize,
                        Gravity.END or Gravity.BOTTOM
                    ).apply {
                        setMargins(0, 0, dp(6), dp(6))
                    }
                )
            }

            card.contentDescription = game.title

            return card
        }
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
                val results = packageManager
                    .queryIntentActivities(intent, 0)

                val apps = results.map {
                    Pair(
                        it.activityInfo.packageName,
                        it.loadLabel(packageManager).toString()
                    )
                }.filter {
                    it.first != packageName
                }.distinctBy {
                    it.first
                }.sortedBy {
                    it.second.lowercase()
                }

                runOnUiThread {

                    if (isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }

                    progress.dismiss()

                    val available = apps.filter { app ->
                        games.none {
                            it.packageId == app.first
                        }
                    }

                    if (available.isEmpty()) {

                        message("No additional applications found.")

                        return@runOnUiThread
                    }

                    val names = available.map {
                        it.second
                    }.toTypedArray()

                    val selected = BooleanArray(names.size)

                    AlertDialog.Builder(this)
                        .setTitle("Select games")
                        .setMultiChoiceItems(
                            names,
                            selected
                        ) { _, index, checked ->
                            selected[index] = checked
                        }
                        .setPositiveButton("Add") { _, _ ->

                            available.forEachIndexed { index, app ->

                                if (selected[index]) {

                                    games.add(
                                        Game(
                                            packageId = app.first,
                                            title = app.second,
                                            platform = "Android"
                                        )
                                    )
                                }
                            }

                            favoritesOnly = false
                            selectedPlatform = if (computeActiveTabs().contains("All")) {
                                "All"
                            } else {
                                "Android"
                            }
                            saveGames()

                            if (isSearchActive) {
                                closeSearch()
                            } else {
                                refreshLibrary()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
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

    private fun openGame(game: Game) {

        val content = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(20), dp(22), dp(22))
        }

        val icon = ImageView(this).apply {

            try {
                setImageDrawable(
                    packageManager.getApplicationIcon(
                        game.packageId
                    )
                )
            } catch (_: Exception) {
                setImageResource(
                    android.R.drawable.ic_menu_help
                )
            }
        }

        content.addView(
            icon,
            LinearLayout.LayoutParams(
                dp(88),
                dp(88)
            )
        )

        content.addView(
            label(game.title, 22f, primary, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(18), 0, dp(5))
            }
        )

        content.addView(
            label(normalizePlatform(game.platform), 14f, accent)
        )

        lateinit var dialog: AlertDialog

        val buttons = row().apply {
            setPadding(0, dp(22), 0, dp(22))
        }

        val play = action("▶ Play") {
            dialog.dismiss()
            launchGame(game)
        }.apply {
            background = rounded(accent)
            setTextColor(this@MainActivity.background)
        }

        buttons.addView(
            play,
            LinearLayout.LayoutParams(
                0,
                dp(50),
                1f
            )
        )

        buttons.addView(
            action(if (game.favorite) "♥" else "♡") {

                game.favorite = !game.favorite

                saveGames()
                refreshLibrary()

                dialog.dismiss()
                openGame(game)

            }.apply {
                textSize = 25f
                contentDescription = "Toggle favorite"
            }
        )

        buttons.addView(
            action("⚙") {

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
            label("Description", 16f, primary, true).apply {
                gravity = Gravity.START
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val description = game.description.ifBlank {
            "No description yet. Tap the settings button to add one."
        }

        content.addView(
            label(description, 15f, secondary).apply {
                setPadding(0, dp(10), 0, dp(12))
                setLineSpacing(dp(3).toFloat(), 1f)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val scroll = ScrollView(this)
        scroll.addView(content)

        dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create()

        dialog.show()

        dialog.window?.setBackgroundDrawable(
            rounded(surface, 22)
        )
    }

    private fun launchGame(game: Game) {

        val intent = packageManager
            .getLaunchIntentForPackage(game.packageId)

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
        val wrapper = column().apply {
            setPadding(dp(22), dp(10), dp(22), dp(4))
        }
        val input = EditText(this).apply {
            hint = "e.g. PS3, Arcade, J2ME"
            if (!initial.equals("Android", ignoreCase = true)) {
                setText(initial)
                setSelection(text.length)
            }
            setTextColor(primary)
            setHintTextColor(secondary)
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(maxCustomPlatformLength))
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

        val content = column().apply {
            setPadding(dp(22), dp(12), dp(22), dp(8))
        }

        val titleInput = EditText(this).apply {
            setText(game.title)
            hint = "Game title"
            setTextColor(primary)
            setHintTextColor(secondary)
            isSingleLine = true
        }

        var chosenPlatform = normalizePlatform(game.platform)
        val existingPlatforms = games
            .map { normalizePlatform(it.platform) }
            .distinctBy { it.lowercase() }
        val platformOptions = (
            (knownPlatformOrder + existingPlatforms)
                .distinctBy { it.lowercase() } +
                "Custom platform…"
            ).toTypedArray()

        val platformPicker = label("Platform: $chosenPlatform", 14f, primary, true).apply {
            background = rounded(muted, 10)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                val currentIndex = platformOptions.indexOfFirst {
                    it.equals(chosenPlatform, ignoreCase = true)
                }.coerceAtLeast(0)
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Select platform")
                    .setSingleChoiceItems(platformOptions, currentIndex) { picker, which ->
                        picker.dismiss()
                        if (which == platformOptions.lastIndex) {
                            showCustomPlatformDialog(chosenPlatform) { custom ->
                                chosenPlatform = custom
                                this@apply.text = "Platform: $chosenPlatform"
                            }
                        } else {
                            chosenPlatform = normalizePlatform(platformOptions[which])
                            this@apply.text = "Platform: $chosenPlatform"
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        val descriptionInput = EditText(this).apply {
            setText(game.description)
            hint = "Write a game description…"
            setTextColor(primary)
            setHintTextColor(secondary)
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP
        }

        content.addView(
            label("Game title", 13f, accent)
        )

        content.addView(titleInput)

        content.addView(
            label("Platform", 13f, accent).apply {
                setPadding(0, dp(14), 0, dp(6))
            }
        )

        content.addView(platformPicker)

        content.addView(
            label("Description", 13f, accent).apply {
                setPadding(0, dp(16), 0, dp(4))
            }
        )

        content.addView(descriptionInput)

        val scroll = ScrollView(this)
        scroll.addView(content)

        AlertDialog.Builder(this)
            .setTitle("Edit game")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->

                game.title = titleInput.text
                    .toString()
                    .trim()
                    .ifBlank { game.title }

                game.platform = normalizePlatform(chosenPlatform)

                game.description = descriptionInput.text
                    .toString()
                    .trim()

                saveGames()
                refreshLibrary()
            }
            .setNeutralButton("Remove") { _, _ ->
                confirmRemove(game)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmRemove(game: Game) {

        AlertDialog.Builder(this)
            .setTitle("Remove game?")
            .setMessage(
                "Remove ${game.title} from GameRack?\n\n" +
                    "The installed application will not be uninstalled."
            )
            .setPositiveButton("Remove") { _, _ ->

                games.remove(game)

                saveGames()
                refreshLibrary()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openSettings() {

        val activePlatforms = computeActiveTabs()
            .filter { it != "All" }
            .joinToString(", ")

        AlertDialog.Builder(this)
            .setTitle("GameRack")
            .setMessage(
                "Version 0.1.0 Alpha\n" +
                    "Development Build 01\n\n" +
                    "Theme: Dark Forest\n" +
                    "Layout: Physical Case Grid\n" +
                    "Columns: $gridColumns\n" +
                    "Sort: ${sortMode.label}\n" +
                    "Platforms: $activePlatforms\n\n" +
                    "Games: ${games.size}\n" +
                    "Favorites: ${games.count { it.favorite }}\n\n" +
                    "More customization options are coming in future builds."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun loadSortMode(): SortMode {
        val saved = prefs.getString("sort_mode", SortMode.NAME_ASC.name)
        return SortMode.entries.firstOrNull { it.name == saved } ?: SortMode.NAME_ASC
    }

    private fun saveGames() {

        val array = JSONArray()

        games.forEach { game ->

            array.put(
                JSONObject().apply {
                    put("package", game.packageId)
                    put("title", game.title)
                    put("description", game.description)
                    put("favorite", game.favorite)
                    put("platform", normalizePlatform(game.platform))
                }
            )
        }

        prefs.edit()
            .putString("library", array.toString())
            .apply()
    }

    private fun loadGames() {

        games.clear()

        try {

            val array = JSONArray(
                prefs.getString("library", "[]") ?: "[]"
            )

            for (index in 0 until array.length()) {

                val item = array.getJSONObject(index)

                games.add(
                    Game(
                        packageId = item.getString("package"),
                        title = item.getString("title"),
                        description = item.optString("description", ""),
                        favorite = item.optBoolean("favorite", false),
                        platform = normalizePlatform(item.optString("platform", "Android"))
                    )
                )
            }

        } catch (_: Exception) {

            message("Unable to read the saved library.")
        }
    }

    private fun message(text: String) {

        Toast.makeText(
            this,
            text,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onDestroy() {
        unregisterSearchBackCallback()
        executor.shutdownNow()
        super.onDestroy()
    }
}
