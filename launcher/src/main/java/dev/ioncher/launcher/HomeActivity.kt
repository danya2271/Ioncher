package dev.ioncher.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.ActivityOptions
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.util.SizeF
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.MotionEvent
import android.animation.ValueAnimator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.ioncher.launcher.bridge.BridgeState
import dev.ioncher.launcher.model.AppEntry
import dev.ioncher.launcher.model.AppRepository
import dev.ioncher.launcher.model.WorkspaceStore
import dev.ioncher.launcher.model.ShortcutEntry
import dev.ioncher.launcher.model.ShortcutKey
import dev.ioncher.launcher.motion.AnimationPreferences
import dev.ioncher.launcher.motion.NativeSpring
import dev.ioncher.launcher.motion.HomeIconVisibility
import dev.ioncher.launcher.motion.HomeSurfaceAnimator
import dev.ioncher.bridge.AnimationSettings
import dev.ioncher.bridge.Protocol
import dev.ioncher.launcher.ui.DrawerGestureLayout
import dev.ioncher.launcher.ui.IconMenu
import dev.ioncher.launcher.ui.AppIconView
import dev.ioncher.launcher.ui.SymbolView
import dev.ioncher.launcher.ui.WorkspacePager
import dev.ioncher.launcher.ui.WorkspaceGrid
import dev.ioncher.launcher.ui.RecentsPanel
import dev.ioncher.launcher.motion.MotionTiming
import dev.ioncher.launcher.motion.RecentsAnimation
import dev.ioncher.launcher.motion.HistoryAnimation
import dev.ioncher.launcher.model.WorkspacePlacement
import java.util.UUID
import java.util.concurrent.Executors

class HomeActivity : Activity() {
    private lateinit var repository: AppRepository
    private lateinit var store: WorkspaceStore
    private lateinit var root: DrawerGestureLayout
    private lateinit var desktop: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var drawerGrid: GridLayout
    private lateinit var drawerScroll: ScrollView
    private lateinit var drawerEmpty: TextView
    private lateinit var search: EditText
    private lateinit var pager: WorkspacePager
    private lateinit var pageNavigation: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var spring: NativeSpring
    private lateinit var recentsPanel: RecentsPanel
    private lateinit var historyBackdrop: dev.ioncher.launcher.ui.HistoryBackdrop
    private lateinit var dropMarker: View
    private lateinit var widgetHost: AppWidgetHost
    private val executor = Executors.newSingleThreadExecutor()
    private val launches = Executors.newSingleThreadExecutor()
    private val launchIpc = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var apps = emptyList<AppEntry>()
    private var pinned = emptyMap<String, ShortcutEntry>()
    private val workspaceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "home" && !isDestroyed && store.refreshHome()) reload()
    }
    private var drawerOpen = false
    private var pendingWidget = -1
    private val homeIcons = mutableListOf<Pair<String, AppIconView>>()
    private var hiddenHomeIcons = emptySet<String>()
    private val homeIconsChanged: (Set<String>) -> Unit = { hidden ->
        hiddenHomeIcons = hidden
        homeIcons.forEach { (app, icon) -> icon.transitionHidden = app in hidden }
    }
    private val publishedArtworks = linkedMapOf<String, android.graphics.drawable.Drawable>() // IPC worker only
    private var artworkSession: android.os.IBinder?=null
    private val iconEntries=java.util.IdentityHashMap<View,AppEntry>()
    private data class AppTile(val target: String, val view: View, val icon: AppIconView, val open: (Rect) -> Unit)
    private data class HomeHit(val tile: AppTile, val bounds: Rect, val icon: Rect)
    private val homeTiles = mutableListOf<AppTile>()
    private var homeHits = emptyList<HomeHit>()
    private val iconViews = LinkedHashMap<String, MutableList<View>>()
    @Volatile private var launchGeneration = 0
    private var pendingLaunch: Runnable? = null
    private var wallpaperPage = .5f
    private var visualDepth = 0f
    private val stableIconBounds = LinkedHashMap<String, Rect>()
    private lateinit var iconMenu: IconMenu
    private var folderOverlay: View? = null
    private data class Drag(val ghost: View, val page: Int, val drop: (Int) -> Unit)
    private var drag: Drag? = null
    private var edge = 0
    private var reloadAfterDrag = false
    private var pinGeneration = 0
    private var pendingPin: LauncherApps.PinItemRequest? = null
    private var lastWallpaperPage = Float.NaN
    @Volatile private var publishedSession: android.os.IBinder? = null
    private val publishTargets = object : Runnable {
        override fun run() {
            if (isDestroyed) return
            val bridge = BridgeState.systemUi
            if (bridge != null && bridge.asBinder() != publishedSession &&
                HomeSurfaceAnimator.foreground) publishHomeTargets()
            main.postDelayed(this, 500)
        }
    }
    private val back = OnBackInvokedCallback {
        when {
            drag != null -> root.workspaceTouch.cancel()
            iconMenu.dismiss() -> Unit
            closeFolder() -> Unit
            !::recentsPanel.isInitialized || !recentsPanel.closeOverview() -> closeDrawer()
        }
    }
    private val callbacks = object : LauncherApps.Callback() {
        override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) {
            if (shortcuts.any { it.isPinned } || store.home.any { ShortcutKey.parse(it)?.packageName == packageName }) reload()
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            val serial = runCatching { repository.profileSerial(user) }.getOrNull()
            if (serial != null) store.removePackageShortcuts(packageName, serial)
            reload()
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AnimationPreferences.initialize(this)
        window.setDecorFitsSystemWindows(false)
        repository = AppRepository(this)
        store = WorkspaceStore(this)
        widgetHost = AppWidgetHost(this, 0x494F)
        pendingWidget = savedInstanceState?.getInt("pendingWidget", -1) ?: -1
        root = DrawerGestureLayout(this)
        // Wallpaper is composed by Android (including live wallpapers), never replaced here.
        root.addView(View(this), FrameLayout.LayoutParams(-1, -1))
        desktop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(12))
            setOnLongClickListener { settings(); true }
        }
        root.addView(desktop, FrameLayout.LayoutParams(-1, -1))
        buildDrawer()
        recentsPanel = RecentsPanel(this)
        root.addView(recentsPanel, FrameLayout.LayoutParams(-1, -1))
        historyBackdrop = dev.ioncher.launcher.ui.HistoryBackdrop(this, root, recentsPanel)
        HistoryAnimation.backdrop = { visible, depth ->
            if (visible) {
                historyBackdrop.show()
                historyBackdrop.progress(MotionTiming.reveal(depth, 0f, 1f))
            } else historyBackdrop.hide()
        }
        HistoryAnimation.backdropReturning = historyBackdrop::returningHome
        HistoryAnimation.exitFrame = historyBackdrop::exitFrame
        RecentsAnimation.overviewBackdrop = historyBackdrop
        RecentsAnimation.host = recentsPanel
        RecentsAnimation.homeTileTap = ::onHomeTileTap
        dropMarker = View(this).apply {
            background = rounded(0x38FFFFFF, 20)
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(dropMarker, FrameLayout.LayoutParams(dp(72), dp(88)))
        iconMenu = IconMenu(root)
        root.workspaceTouch.onDrag = ::workspaceDrag
        root.workspaceTouch.onCancel = {
            iconMenu.dismiss()
            endDrag(null)
        }
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            desktop.setPadding(bars.left, dp(4) + bars.top, bars.right, dp(8) + bars.bottom)
            drawer.setPadding(dp(22) + bars.left, dp(12) + bars.top,
                dp(22) + bars.right, dp(12) + maxOf(bars.bottom, ime.bottom))
            insets
        }
        spring = NativeSpring { value ->
            val fraction = value.coerceIn(0f, 1f)
            root.progress = fraction
            drawer.translationY = (1f - fraction) * root.height
            desktop.alpha = 1f - fraction * .4f
            desktop.translationY = -fraction * dp(24)
            if (!drawerOpen && value == 0f) drawer.visibility = View.GONE
        }
        root.hold = { spring.snap(root.progress) }
        root.canSwipe = { downY, dy ->
            if (RecentsAnimation.active || HistoryAnimation.active || iconMenu.visible || folderOverlay != null || drag != null) false
            else if (drawerOpen) dy > 0 && !search.hasFocus() && !drawerScroll.canScrollVertically(-1)
            else dy < 0 && downY > root.height * 0.68f
        }
        root.drag = { value ->
            drawer.visibility = View.VISIBLE
            desktop.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // Keep the drawer visible through the start of the drag.
            drawerOpen = true
            spring.snap(value)
        }
        root.release = { value, velocity ->
            drawerOpen = if (kotlin.math.abs(velocity) > 0.6f) velocity > 0 else value > 0.5f
            if (drawerOpen) drawer.visibility = View.VISIBLE
            desktop.importantForAccessibility = if (drawerOpen)
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            spring.flingTo(if (drawerOpen) 1f else 0f, velocity)
        }
        root.post { spring.snap(0f) }
        store.observeHome(workspaceListener)
        repository.launcherApps.registerCallback(callbacks, main)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        HomeIconVisibility.bind(root, homeIconsChanged)
        renderDesktop()
        HomeSurfaceAnimator.target = { packageName ->
            stableIconBounds[packageName]?.let(::Rect)
        }
        RecentsAnimation.iconTarget = HomeSurfaceAnimator.target
        HomeSurfaceAnimator.environment = ::animateEnvironment
        RecentsAnimation.environment = ::animateEnvironment
        main.post(publishTargets)
        reload()
        PinShortcutActivity.take(intent)?.let(::showPinRequest)
    }
    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
    }
    override fun onResume() {
        super.onResume()
        HomeSurfaceAnimator.foreground = true
        root.post { HomeIconVisibility.refresh() }
        if (!HomeSurfaceAnimator.active && !RecentsAnimation.active && !HistoryAnimation.active) animateEnvironment(0f)
        root.post { publishHomeTargets() }
    }
    override fun onPause() {
        HomeSurfaceAnimator.foreground = false
        root.workspaceTouch.cancel()
        iconMenu.dismiss(); closeFolder()
        pinGeneration++; pendingPin = null
        closeDrawer(immediate = true)
        super.onPause()
    }
    override fun onStop() {
        widgetHost.stopListening()
        super.onStop()
    }
    override fun onDestroy() {
        generation++
        HomeIconVisibility.unbind(root)
        store.stopObservingHome(workspaceListener)
        repository.launcherApps.unregisterCallback(callbacks)
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        spring.close()
        HomeSurfaceAnimator.target = null
        HomeSurfaceAnimator.environment = null
        RecentsAnimation.environment = null
        historyBackdrop.hide(); HistoryAnimation.backdrop = null; HistoryAnimation.backdropReturning = null
        HistoryAnimation.exitFrame = null
        main.removeCallbacks(publishTargets)
        launchGeneration++
        pendingLaunch?.run(); pendingLaunch = null
        RecentsAnimation.overviewBackdrop = null
        RecentsAnimation.host = null
        RecentsAnimation.homeTileTap = null
        RecentsAnimation.iconTarget = null
        executor.shutdownNow()
        launches.shutdownNow()
        launchIpc.shutdownNow()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pendingWidget", pendingWidget)
        super.onSaveInstanceState(outState)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        root.workspaceTouch.cancel()
        iconMenu.dismiss(); closeFolder()
        pinGeneration++; pendingPin = null
        closeDrawer(immediate = true)
        PinShortcutActivity.take(intent)?.let { showPinRequest(it); return }
        if (HomeSurfaceAnimator.foreground && !intent.hasExtra("ioncher_recents_session") &&
            ::recentsPanel.isInitialized && recentsPanel.closeOverview()) return
        // A return from an app must keep its icon on the same page throughout settlement.
        // Repeated HOME while already on the desktop may return to the first page.
        if (HomeSurfaceAnimator.foreground && !HomeSurfaceAnimator.active && !RecentsAnimation.active &&
            !intent.hasExtra("ioncher_recents_session") &&
            ::pager.isInitialized) pager.setPage(0)
    }
    private fun reload() {
        if (isDestroyed) return
        val token = ++generation
        executor.execute {
            val loaded = runCatching { repository.load() }
            val shortcuts = runCatching { repository.loadPinned() }.getOrDefault(emptyMap())
            main.post {
                if (isDestroyed || token != generation) return@post
                if (drag != null) { reloadAfterDrag = true; return@post }
                loaded.onSuccess {
                    apps = it
                    pinned = shortcuts
                    recentsPanel.labels(it.associate { app -> app.component.packageName to app.label })
                    store.initialize(it)
                    store.restoreMissingPins(shortcuts.values.map { entry -> entry.identity })
                    renderDesktop()
                    renderDrawer()
                    displayPendingPin()
                }.onFailure { toast("Не удалось загрузить приложения") }
            }
        }
    }
    private fun buildDrawer() {
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFAF2F2F7.toInt(), 32)
            visibility = View.GONE
            isClickable = true
            isFocusableInTouchMode = true
            elevation = dp(12).toFloat()
        }
        drawer.addView(View(this).apply { background = rounded(0xFFC9CAD0.toInt(), 3) },
            LinearLayout.LayoutParams(dp(34), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(20)
            })
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("Библиотека", 32f, INK).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = -.035f
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        heading.addView(iconButton("close", "Закрыть библиотеку", INK, 0xFFE4E4E9.toInt()) {
            closeDrawer()
        }, LinearLayout.LayoutParams(dp(36), dp(36)))
        drawer.addView(heading)
        drawer.addView(label("Все приложения под рукой", 14f, SECONDARY),
            LinearLayout.LayoutParams(-1, dp(32)))
        val searchBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            background = rounded(0xFFE4E5EB.toInt(), 15)
        }
        searchBar.addView(SymbolView(this, "search", SECONDARY),
            LinearLayout.LayoutParams(dp(21), dp(21)))
        search = EditText(this).apply {
            hint = "Поиск приложений"
            setSingleLine(true)
            textSize = 17f
            setTextColor(INK)
            setHintTextColor(SECONDARY)
            setPadding(dp(9), 0, dp(4), 0)
            background = null
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            contentDescription = "Поиск приложений"
        }
        searchBar.addView(search, LinearLayout.LayoutParams(0, -1, 1f))
        drawer.addView(searchBar, LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(4); bottomMargin = dp(18)
        })
        drawerEmpty = label("Ничего не найдено", 16f, SECONDARY).apply {
            gravity = Gravity.CENTER; visibility = View.GONE
        }
        drawer.addView(drawerEmpty, LinearLayout.LayoutParams(-1, dp(72)))
        drawerGrid = GridLayout(this)
        drawerScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(drawerGrid)
        }
        drawer.addView(drawerScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderDrawer()
            override fun afterTextChanged(s: Editable?) {}
        })
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
    }
    private fun workspaceEntries() = store.home.filter { key ->
        key == WorkspacePlacement.EMPTY || key.startsWith(ShortcutKey.PREFIX) ||
            (key.startsWith("folder:") && key in store.folders) ||
            (key !in store.hidden && apps.any { it.key == key })
    }
    private fun renderDesktop() {
        iconViews.clear()
        iconEntries.clear()
        homeIcons.clear()
        homeTiles.clear()
        if (!::pager.isInitialized) {
            pager = WorkspacePager(this).apply {
                contentDescription = "Рабочие столы"
                onViewportChanged = { _, height ->
                    val rowHeight = dp(86) + (resources.configuration.fontScale.coerceAtLeast(1f) - 1f) * dp(24)
                    val rows = ((height - dp(12)) / rowHeight).toInt().coerceIn(2, 6)
                    if (rows != store.rows) { store.rows = rows; renderDesktop() }
                }
            }
            desktop.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
            pageNavigation = LinearLayout(this).apply { gravity = Gravity.CENTER }
            desktop.addView(pageNavigation, LinearLayout.LayoutParams(-1, dp(24)))
            val searchPill = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                background = touchBackground(0x35FFFFFF, 20)
                isFocusable = true
                contentDescription = "Поиск · Библиотека"
                addView(SymbolView(this@HomeActivity, "search"),
                    LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) })
                addView(label("Поиск", 13f).apply { typeface = Typeface.DEFAULT_BOLD })
                setOnClickListener { openDrawer() }
                setOnLongClickListener { settings(); true }
            }
            desktop.addView(searchPill, LinearLayout.LayoutParams(-2, dp(36)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(2); bottomMargin = dp(10)
            })
            dock = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = glass(0x55E9EAFF, 30)
                setPadding(dp(7), dp(10), dp(7), dp(10))
                setOnLongClickListener { settings(); true }
            }
            desktop.addView(dock, LinearLayout.LayoutParams(-1, dp(84)).apply {
                marginStart = dp(16); marginEnd = dp(16)
            })
        }
        pager.removeAllViews()
        pageNavigation.removeAllViews()
        dock.removeAllViews()
        val entries = workspaceEntries()
        val widgets = widgetHost.appWidgetIds.any { it != pendingWidget }
        val widgetPages = if (widgets) 1 else 0
        val count = ((entries.size + store.pageSize - 1) / store.pageSize).coerceAtLeast(1) + widgetPages
        store.page = store.page.coerceIn(0, count - 1)
        if (widgets) {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(6), dp(20), dp(6))
            }
            addWidgets(content)
            pager.addView(ScrollView(this).apply { addView(content) }, FrameLayout.LayoutParams(-1, -1))
        }
        repeat(count - widgetPages) { page ->
            val grid = WorkspaceGrid(this, store.columns, store.rows).apply {
                setPadding(dp(16), dp(4), dp(16), dp(8))
                isLongClickable = true
                setOnLongClickListener { settings(); true }
            }
            for (key in entries.drop(page * store.pageSize).take(store.pageSize)) {
                if (key == WorkspacePlacement.EMPTY) grid.addView(Space(this))
                else if (key.startsWith(ShortcutKey.PREFIX)) {
                    // Reserve the cell even while a profile is unavailable. Never substitute
                    // the owning package's main activity for an unavailable shortcut.
                    grid.addView(pinned[key]?.let(::shortcutTile) ?: Space(this))
                } else if (key.startsWith("folder:")) grid.addView(folderTile(key))
                else apps.find { it.key == key }?.let { grid.addView(appTile(it, trackIcon = true)) }
            }
            pager.addView(grid, FrameLayout.LayoutParams(-1, -1))
        }
        val dots = mutableListOf<View>()
        if (count > 1) repeat(count) { page ->
            val dot = FrameLayout(this).apply {
                contentDescription = "Страница ${page + 1} из $count"
                isSelected = page == store.page
                isFocusable = true
                background = touchBackground(Color.TRANSPARENT, 20)
                addView(View(this@HomeActivity).apply {
                    background = rounded(if (page == store.page) Color.WHITE else 0x66FFFFFF, 4)
                    dots.add(this)
                }, FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER))
                setOnClickListener { pager.setPage(page) }
            }
            pageNavigation.addView(dot, LinearLayout.LayoutParams(dp(32), dp(32)))
        }
        pager.onPageChanged = { page ->
            store.page = page
            dots.forEachIndexed { index, dot ->
                dot.background = rounded(if (index == page) Color.WHITE else 0x66FFFFFF, 4)
                (dot.parent as View).isSelected = index == page
            }
            root.post { publishHomeTargets() }
        }
        pager.onPagePositionChanged = { position ->
            wallpaperPage = if (pager.childCount > 1)
                (position / (pager.childCount - 1)).coerceIn(0f, 1f) else .5f
            updateWallpaper()
            if (kotlin.math.abs(position - pager.currentPage) < .001f)
                root.post { publishHomeTargets() }
        }
        pager.setPage(store.page, animate = false)
        store.dock.take(4).forEach { key ->
            apps.find { it.key == key && it.key !in store.hidden }?.let {
                dock.addView(appTile(it, compact = true, trackIcon = true), LinearLayout.LayoutParams(0, dp(64), 1f))
            }
        }
        root.post { publishHomeTargets() }
    }
    private fun renderDrawer() {
        if (!::drawerGrid.isInitialized) return
        drawerGrid.removeAllViews()
        drawerGrid.columnCount = store.columns
        val query = search.text.toString().trim()
        val matches = apps.filter { it.key !in store.hidden && it.label.contains(query, ignoreCase = true) }
        drawerEmpty.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
        matches.forEach { addTile(drawerGrid, appTile(it, onLight = true), store.columns) }
        completeGrid(drawerGrid)
    }
    private fun appTile(app: AppEntry, compact: Boolean = false, trackIcon: Boolean = false,
                        onLight: Boolean = false, folder: String? = null): View {
        val icon = AppIconView(this, app.icon, app.work)
        val tile = iconTile(app.label, icon, app.work, compact, onLight)
        tile.setOnLongClickListener {
            armDrag(tile, icon, trackIcon && !compact) { slot -> place(app.key, slot, folder) }
            appMenu(app, icon)
            true
        }
        tile.setOnClickListener { launch(app, icon) }
        if (trackIcon) trackHomeIcon(app, icon)
        if (trackIcon && app.user == android.os.Process.myUserHandle()) {
            iconViews.getOrPut(app.component.packageName) { mutableListOf() }.add(icon)
            homeTiles += AppTile(app.component.flattenToString(), tile, icon) { bounds ->
                launch(app, icon, bounds, fromHomeTap = true)
            }
        }
        return tile
    }
    private fun shortcutTile(entry: ShortcutEntry): View {
        val work = entry.user != android.os.Process.myUserHandle()
        val icon = AppIconView(this, entry.icon, work)
        // Shortcut actions are not package launch targets or live-task resume candidates.
        return iconTile(entry.label, icon, work, false, false).apply {
            if (!entry.enabled) alpha = .5f
            else if (!work) {
                homeIcons.add(entry.iconKey to icon)
                icon.transitionHidden = entry.iconKey in hiddenHomeIcons
                homeTiles += AppTile(entry.iconKey, this, icon) { bounds -> launchShortcut(entry, icon, bounds) }
            }
            setOnClickListener {
                if (entry.enabled) launchShortcut(entry, icon) else toast("Ярлык недоступен")
            }
            setOnLongClickListener {
                armDrag(this, icon, true) { place(entry.identity.key, it) }
                iconMenu.show(icon, entry.label) {
                    item("Убрать с рабочего стола", "close", true) { changeShortcut(entry, false) }
                }
                true
            }
        }
    }
    private fun iconTile(title: String, icon: AppIconView, work: Boolean, compact: Boolean, onLight: Boolean): LinearLayout {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(if (compact) 2 else 6), dp(2), dp(3))
            isFocusable = true
            contentDescription = title + if (work) ", рабочий профиль" else ""
            background = touchBackground(Color.TRANSPARENT, 18)
        }
        val size = if (store.columns >= 6) 42 else if (store.columns == 5) 50 else 58
        tile.addView(icon, LinearLayout.LayoutParams(dp(size), dp(size)))
        tile.setOnTouchListener { _, event ->
            if (ValueAnimator.areAnimatorsEnabled()) when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> icon.animate().scaleX(.88f).scaleY(.88f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }
            false
        }
        if (!compact) tile.addView(label(title, 11.5f, if (onLight) INK else Color.WHITE).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            if (!onLight) setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0x55000000)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, dp(24)))
        return tile
    }
    private fun folderTile(key: String): View {
        val members = store.folders[key].orEmpty()
        val names = members.mapNotNull { k -> apps.find { it.key == k }?.label }.take(3)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            contentDescription = "Папка: ${names.joinToString()}"
            background = touchBackground(Color.TRANSPARENT, 18)
            val preview = GridLayout(this@HomeActivity).apply {
                columnCount = 3
                background = glass(0x55E9EAFF, 14)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            members.mapNotNull { k -> apps.find { it.key == k && k !in store.hidden } }.take(9)
                .forEachIndexed { index, app ->
                    preview.addView(AppIconView(this@HomeActivity, app.icon, app.work).also { trackHomeIcon(app, it) },
                        GridLayout.LayoutParams(GridLayout.spec(index / 3), GridLayout.spec(index % 3)).apply {
                            width = dp(13); height = dp(13); setMargins(dp(1), dp(1), dp(1), dp(1))
                        })
                }
            addView(preview, LinearLayout.LayoutParams(dp(58), dp(58)))
            setOnLongClickListener {
                armDrag(this, preview, true) { place(key, it) }
                iconMenu.show(preview, "Папка") {
                    item("Разобрать папку", "grid") { unpackFolder(key) }
                }
                true
            }
            addView(label("Папка", 11.5f).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, dp(24)))
            setOnClickListener {
                val entries = members.mapNotNull { k -> apps.find { it.key == k && k !in store.hidden } }
                val overlay = FrameLayout(this@HomeActivity).apply {
                    elevation = dp(14).toFloat(); setBackgroundColor(0x55000000)
                    setOnClickListener { closeFolder() }
                }
                val panel = LinearLayout(this@HomeActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(22), dp(20), dp(16))
                    background = glass(0xF5F2F2F7.toInt(), 30)
                }
                panel.addView(label("Папка", 28f, INK).apply {
                    gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(-1, dp(54)))
                val grid = GridLayout(this@HomeActivity).apply { columnCount = 3 }
                entries.forEach { app ->
                    val tile = appTile(app, onLight = true, folder = key)
                    tile.setOnClickListener {
                        val bounds = visibleIcon((tile as LinearLayout).getChildAt(0))
                        closeFolder()
                        launch(app, sourceBounds = bounds)
                    }
                    addTile(grid, tile, 3)
                }
                completeGrid(grid)
                panel.addView(ScrollView(this@HomeActivity).apply { addView(grid) },
                    LinearLayout.LayoutParams(-1, 0, 1f))
                panel.addView(action("Разобрать папку") {
                        closeFolder()
                        unpackFolder(key)
                    }.apply { setTextColor(BLUE) }, LinearLayout.LayoutParams(-1, dp(48)))
                panel.isClickable = true
                overlay.addView(panel, FrameLayout.LayoutParams((root.width * .88f).toInt(),
                    (dp(160) + dp(98) * ((entries.size + 2) / 3)).coerceAtMost((root.height * .7f).toInt()),
                    Gravity.CENTER))
                folderOverlay = overlay
                root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
            }
        }
    }
    private fun closeFolder(): Boolean {
        val overlay = folderOverlay ?: return false
        folderOverlay = null
        root.removeView(overlay)
        return true
    }
    private fun addTile(grid: GridLayout, tile: View, columns: Int) {
        val index = grid.childCount
        grid.addView(tile, GridLayout.LayoutParams(
            GridLayout.spec(index / columns),
            GridLayout.spec(index % columns, 1f),
        ).apply {
            width = 0; height = dp(94)
            setMargins(0, dp(2), 0, dp(2))
        })
    }
    private fun completeGrid(grid: GridLayout) {
        if (grid.childCount == 0) return
        while (grid.childCount % grid.columnCount != 0)
            addTile(grid, Space(this), grid.columnCount)
    }
    private fun unpackFolder(key: String) {
        val members = store.folders.remove(key) ?: return
        val cell = store.home.indexOf(key)
        if (cell >= 0) { store.home.removeAt(cell); store.home.addAll(cell, members) }
        saveWorkspace()
    }
    private fun armDrag(tile: View, icon: View, moving: Boolean, drop: (Int) -> Unit) {
        root.workspaceTouch.arm(tile) {
            if (!icon.isAttachedToWindow || icon.width == 0 || icon.height == 0 ||
                RecentsAnimation.active || HistoryAnimation.active) return@arm
            icon.animate().cancel(); icon.scaleX = 1f; icon.scaleY = 1f
            val bitmap = android.graphics.Bitmap.createBitmap(icon.width, icon.height, android.graphics.Bitmap.Config.ARGB_8888)
            icon.draw(android.graphics.Canvas(bitmap))
            val ghost = ImageView(this).apply {
                setImageBitmap(bitmap); elevation = dp(18).toFloat(); scaleX = 1.12f; scaleY = 1.12f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            drag = Drag(ghost, pager.currentPage, drop)
            iconMenu.dismiss(); closeFolder()
            if (moving) tile.alpha = 0f
            closeDrawer(immediate = true)
            root.addView(ghost, FrameLayout.LayoutParams(icon.width, icon.height))
            pager.addView(WorkspaceGrid(this, store.columns, store.rows).apply {
                setPadding(dp(16), dp(4), dp(16), dp(8))
            }, FrameLayout.LayoutParams(-1, -1))
            val first = if (pager.getChildAt(0) is WorkspaceGrid) 0 else 1
            pager.setPage(pager.currentPage.coerceAtLeast(first), animate = false)
        }
    }
    private fun place(key: String, slot: Int, folder: String? = null) {
        if (!store.placeVisible(workspaceEntries(), key, slot, folder)) { toast("Нет места на рабочем столе"); return }
        store.hidden.remove(key)
        store.save()
    }
    private val edgeTurn = Runnable {
        if (drag != null && edge != 0) {
            val page = pager.currentPage + edge
            if (page in 0 until pager.childCount && pager.getChildAt(page) is WorkspaceGrid) {
                pager.setPage(page)
                dropMarker.visibility = View.GONE
            }
        }
    }
    private fun workspaceDrag(x: Float, y: Float, end: Boolean, cancelled: Boolean) {
        val current = drag ?: return
        val ghost = current.ghost
        ghost.translationX = x - ghost.layoutParams.width / 2f
        ghost.translationY = y - ghost.layoutParams.height * .76f
        val direction = when {
            x < dp(28) -> -1
            x > root.width - dp(28) -> 1
            else -> 0
        } // WorkspacePager positions higher page indices to the right in either grid direction.
        if (edge != direction) {
            main.removeCallbacks(edgeTurn); edge = direction
            if (edge != 0) main.postDelayed(edgeTurn, 420)
        }
        val grid = pager.getChildAt(pager.currentPage) as? WorkspaceGrid
        var slot: Int? = null
        dropMarker.visibility = View.GONE
        if (!cancelled && grid != null && grid.width > 0) {
            val rootXY = IntArray(2); root.getLocationOnScreen(rootXY)
            val xy = IntArray(2); grid.getLocationOnScreen(xy)
            val left = xy[0] - rootXY[0]; val top = xy[1] - rootXY[1]
            val localX = x - left; val localY = y - top
            if (localX >= 0 && localX < grid.width && localY >= 0 && localY < grid.height) {
                val index = grid.cellAt(localX, localY)
                val bounds = grid.cellBounds(index)
                val page = pager.currentPage - if (pager.getChildAt(0) is WorkspaceGrid) 0 else 1
                slot = (page * store.pageSize + index).takeIf { it in 0..4095 }
                if (slot != null) {
                    if (dropMarker.layoutParams.width != bounds.width() || dropMarker.layoutParams.height != bounds.height())
                        dropMarker.layoutParams = FrameLayout.LayoutParams(bounds.width(), bounds.height())
                    dropMarker.translationX = (left + bounds.left).toFloat()
                    dropMarker.translationY = (top + bounds.top).toFloat()
                    dropMarker.visibility = View.VISIBLE
                }
            }
        }
        if (end) endDrag(slot)
    }
    private fun endDrag(slot: Int?) {
        val current = drag ?: return
        drag = null; edge = 0; main.removeCallbacks(edgeTurn)
        dropMarker.visibility = View.GONE; root.removeView(current.ghost)
        if (slot == null) store.page = current.page else current.drop(slot)
        renderDesktop(); renderDrawer()
        if (reloadAfterDrag) { reloadAfterDrag = false; reload() }
    }
    private fun trackHomeIcon(app: AppEntry, icon: AppIconView) {
        if (app.user != android.os.Process.myUserHandle()) return
        val name = app.component.packageName
        homeIcons.add(name to icon)
        iconEntries[icon]=app
        icon.transitionHidden = name in hiddenHomeIcons
    }
    private fun visibleIcon(view: View?): Rect? = view?.let {
        val bounds = Rect()
        if (it.isShown && it.getGlobalVisibleRect(bounds) && !bounds.isEmpty) bounds else null
    }
    private fun onHomeTileTap(component: String, x: Float, y: Float) {
        if (isDestroyed || drawerOpen || drag != null || iconMenu.visible || folderOverlay != null) return
        val hit = homeHits.firstOrNull {
            it.tile.target == component && it.bounds.contains(x.toInt(), y.toInt())
        } ?: return
        // The layout may have changed since publication (e.g. a package reload or page change).
        if (homeTiles.any { it === hit.tile } && hit.tile.view.isEnabled && visibleIcon(hit.tile.view) != null)
            hit.tile.open(hit.icon)
    }
    private fun publishHomeTargets() {
        if (isDestroyed || !::root.isInitialized) return
        if (!HomeSurfaceAnimator.foreground || visualDepth > .001f ||
            HomeSurfaceAnimator.active || RecentsAnimation.active || HistoryAnimation.active || drag != null) return
        if (drawerOpen) return
        val appTargets = apps.asSequence().filter { it.user == android.os.Process.myUserHandle() }
            .mapNotNull { app ->
                val tile=iconViews[app.component.packageName]?.asReversed()?.firstOrNull { visibleIcon(it)!=null }
                val bounds=visibleIcon(tile)
                val displayed=iconEntries[tile] ?: app
                if(bounds!=null) displayed.component.flattenToString() to bounds else null
            }.distinctBy { it.first.substringBefore('/') }.take(128).toList()
        stableIconBounds.clear()
        appTargets.forEach { (component, bounds) ->
            android.content.ComponentName.unflattenFromString(component)?.let {
                stableIconBounds[it.packageName] = Rect(bounds)
            }
        }
        val hits = homeTiles.asReversed().asSequence().mapNotNull { tile ->
            val bounds = visibleIcon(tile.view)
            val icon = visibleIcon(tile.icon)
            if (bounds != null && icon != null) HomeHit(tile, bounds, icon) else null
        }.take(128).toList()
        homeHits = hits
        val bridge = BridgeState.systemUi ?: return
        publishedSession = bridge.asBinder()
        val shortcutTargets = hits.filter { dev.ioncher.bridge.ShortcutIcon.valid(it.tile.target) }
            .map { it.tile.target to it.icon }
        val targets = (shortcutTargets + appTargets).take(128)
        val images = buildMap {
            val byKey = pinned.values.associateBy { it.iconKey }
            targets.forEach { (component, _) ->
                val image = byKey[component]?.icon ?: apps.find { it.component.flattenToString() == component }?.icon
                if (image != null) put(component, image)
            }
        }
        executor.execute {
            runCatching { bridge.setHomeTapTargets(hits.map { it.tile.target }.toTypedArray(),
                hits.map { it.bounds }.toTypedArray()) }.onFailure { publishedSession = null }
            if(artworkSession!=bridge.asBinder()){publishedArtworks.clear();artworkSession=bridge.asBinder()}
            images.forEach { (component, drawable) ->
                if (publishedArtworks[component] !== drawable) runCatching {
                    val image = dev.ioncher.launcher.ui.IconArtwork.render(drawable, resources)
                    try { bridge.setHomeIconArtwork(component, image); publishedArtworks[component] = drawable }
                    finally { image.recycle() }
                }
            }
            publishedArtworks.keys.retainAll(images.keys)
            runCatching { bridge.setHomeTargets(targets.map { it.first }.toTypedArray(),
                targets.map { it.second }.toTypedArray()) }
                .onFailure { publishedSession = null }
        }
    }
    private fun updateWallpaper() {
        val token = root.windowToken ?: return
        if (wallpaperPage == lastWallpaperPage) return
        runCatching {
            val manager = getSystemService(WallpaperManager::class.java)
            manager.setWallpaperOffsetSteps(if (pager.childCount > 1) 1f / (pager.childCount - 1) else 1f, 1f)
            // Only paging changes offsets. App depth is a centered surface zoom in SystemUI.
            manager.setWallpaperOffsets(token, wallpaperPage, .5f)
            lastWallpaperPage = wallpaperPage
        }
    }
    private fun animateEnvironment(depth: Float) {
        visualDepth = depth.coerceIn(0f, 1f)
        // Shell leaves HOME full-size during recents: retreat the desktop, not its overlay.
        val viewDepth = if (HomeSurfaceAnimator.active && !RecentsAnimation.active) 0f else visualDepth
        desktop.scaleX = 1f - viewDepth * .12f
        desktop.scaleY = desktop.scaleX
        if (!drawerOpen) desktop.alpha = 1f - viewDepth * .18f
        // SystemUI's compositor effect layer owns blur during app/recents transitions.
        // Blurring this workspace's large View tree again invalidates and rerasterizes it
        // on nearly every gesture frame, increasing UI/GPU work without adding depth.
    }
    private fun launchShortcut(entry: ShortcutEntry, icon: View, source: Rect? = null) {
        icon.animate().cancel(); icon.scaleX = 1f; icon.scaleY = 1f
        val bounds = source ?: visibleIcon(icon)
        closeDrawer(immediate = true); closeFolder()
        val options = bounds?.let {
            val origin = IntArray(2); root.getLocationOnScreen(origin)
            ActivityOptions.makeScaleUpAnimation(root, it.left - origin[0], it.top - origin[1], it.width(), it.height()).toBundle()
        }
        val token = ++launchGeneration
        pendingLaunch?.run(); pendingLaunch = null
        val key = entry.identity
        val bridge = BridgeState.systemUi
        val time = android.os.SystemClock.uptimeMillis()
        fun dispatch(prepared: Bundle?) {
            if (token != launchGeneration || isDestroyed) return
            runCatching {
                check(repository.profileSerial(entry.user) == key.serial)
                repository.launcherApps.startShortcut(key.packageName, key.id, bounds, prepared ?: options, entry.user)
            }.onFailure {
                if (prepared != null) runCatching { bridge?.cancelLaunch(time) }
                main.post { if (!isDestroyed) toast("Ярлык недоступен или профиль заблокирован") }
            }
        }
        if (bounds == null || bridge == null || entry.user != android.os.Process.myUserHandle()) {
            launches.execute { dispatch(null) }; return
        }
        val attempt = dev.ioncher.launcher.motion.LaunchAttempt()
        val deadline = Runnable { if (attempt.dispatch()) launches.execute { dispatch(null) } }
        main.postDelayed(deadline, 120)
        pendingLaunch = Runnable { main.removeCallbacks(deadline); attempt.cancel() }
        launchIpc.execute {
            val prepared = runCatching {
                if (!attempt.pending()) return@runCatching null
                bridge.prepareShortcutLaunch(key.packageName, entry.iconKey, entry.user, bounds, time)
            }.getOrNull()
            main.removeCallbacks(deadline)
            if (token == launchGeneration && attempt.dispatch()) dispatch(prepared)
            else if (prepared != null) runCatching { bridge.cancelLaunch(time) }
        }
    }
    private fun showPinRequest(request: LauncherApps.PinItemRequest) {
        pendingPin = request
        if (root.isLaidOut) root.post { displayPendingPin() }
    }
    private fun displayPendingPin() {
        val request = pendingPin ?: return
        if (!root.isLaidOut) { root.post { displayPendingPin() }; return }
        pendingPin = null
        val generation = ++pinGeneration
        executor.execute {
            val entry = runCatching { if (request.isValid) request.shortcutInfo?.let(repository::shortcutEntry) else null }.getOrNull()
            main.post {
                if (generation != pinGeneration || isDestroyed || entry == null || !entry.enabled) return@post
                showPlacement(entry, request)
            }
        }
    }
    private fun showPlacement(entry: ShortcutEntry, request: LauncherApps.PinItemRequest? = null) {
        closeFolder()
        closeDrawer(immediate = true)
        val key = entry.identity
        fun accept(slot: Int?) {
            if (request == null) { changeShortcut(entry, true, slot); return }
            val accepted = runCatching {
                store.canPlaceShortcut(key) && repository.launcherApps.hasShortcutHostPermission() &&
                    repository.profileSerial(entry.user) == key.serial && request.isValid && request.accept()
            }.getOrDefault(false)
            if (accepted) installShortcut(entry, slot) else toast("Не удалось добавить ярлык")
        }
        iconMenu.show(null, entry.label) {
            pinPreview(entry.label, key.packageName, entry.icon, { tile, icon ->
                armDrag(tile, icon, false) { accept(it) }
            }, { accept(null) })
        }
    }
    private fun installShortcut(entry: ShortcutEntry, slot: Int?) {
        val key = entry.identity
        val placed = if (slot == null) store.placeShortcut(key) else
            store.placeVisible(workspaceEntries(), key.key, slot).also { if (it) store.save() }
        if (!placed) { toast("Нет места на рабочем столе"); return }
        pinned = pinned + (key.key to entry)
        val index = workspaceEntries().indexOf(key.key)
        if (index >= 0) store.page = index / store.pageSize + if (pager.getChildAt(0) is WorkspaceGrid) 0 else 1
        renderDesktop(); reload()
        toast("Ярлык добавлен")
    }
    private fun changeShortcut(entry: ShortcutEntry, add: Boolean, slot: Int? = null) {
        val key = entry.identity
        if (add && !store.canPlaceShortcut(key)) { toast("Нет места на рабочем столе"); return }
        executor.execute {
            val changed = runCatching { repository.changePin(key, entry.user, add) }.getOrDefault(false)
            main.post {
                if (!changed) {
                    if (!isDestroyed) toast("Не удалось изменить ярлык")
                    return@post
                }
                if (!isDestroyed && add) installShortcut(entry, slot)
                else {
                    val workspace = WorkspaceStore(applicationContext)
                    if (add) workspace.placeShortcut(key) else workspace.removeShortcut(key)
                }
            }
        }
    }
    private fun launch(app: AppEntry, icon: View? = null, sourceBounds: Rect? = null, fromHomeTap: Boolean = false) {
        icon?.let { it.animate().cancel(); it.scaleX = 1f; it.scaleY = 1f }
        val bounds = (sourceBounds ?: visibleIcon(icon))?.let(::Rect)
        closeDrawer()
        val bridge = BridgeState.systemUi
        val token = ++launchGeneration
        pendingLaunch?.run(); pendingLaunch = null
        val options = bounds?.let {
            val xy = IntArray(2); root.getLocationOnScreen(xy)
            ActivityOptions.makeScaleUpAnimation(root, it.left - xy[0], it.top - xy[1],
                it.width(), it.height()).toBundle()
        }
        val dispatchApp = {
            if (!isDestroyed && token == launchGeneration) {
                try { repository.launcherApps.startMainActivity(app.component, app.user, bounds, options) }
                catch (_: RuntimeException) { main.post { if (!isDestroyed) toast("Приложение недоступно или профиль заблокирован") } }
            }
        }
        val start = { if (!isDestroyed && !launches.isShutdown) launches.execute(dispatchApp) }
        if (bridge == null || bounds == null) { start(); return }
        // Binder admission completes before launching. A deadline preserves ordinary HOME if
        // SystemUI stops answering; never block the UI looper on privileged IPC.
        val requestTime = android.os.SystemClock.uptimeMillis()
        val attempt = dev.ioncher.launcher.motion.LaunchAttempt()
        val deadline = Runnable {
            if (attempt.dispatch()) {
                start()
                launchIpc.execute { runCatching { bridge.cancelLaunch(requestTime) } }
            }
        }
        main.postDelayed(deadline, 120)
        pendingLaunch = Runnable {
            main.removeCallbacks(deadline)
            if (attempt.cancel()) launchIpc.execute { runCatching { bridge.cancelLaunch(requestTime) } }
        }
        val claim = object : dev.ioncher.bridge.ILaunchClaim.Stub() {
            private fun authenticate(uptime: Long) {
                check(uptime == requestTime)
                val uid = android.os.Binder.getCallingUid()
                check(uid == packageManager.getPackageUid(dev.ioncher.bridge.Protocol.SYSTEM_UI_PACKAGE, 0) &&
                    packageManager.checkSignatures("android", dev.ioncher.bridge.Protocol.SYSTEM_UI_PACKAGE) ==
                    android.content.pm.PackageManager.SIGNATURE_MATCH)
            }
            override fun claim(uptime: Long): Boolean {
                authenticate(uptime)
                if (token != launchGeneration || !attempt.claimResume()) return false
                main.removeCallbacks(deadline)
                return true
            }
            override fun aborted(uptime: Long) {
                authenticate(uptime)
                if (attempt.abortResume()) main.post {
                    if (fromHomeTap || HomeSurfaceAnimator.foreground) start()
                }
            }
        }
        launchIpc.execute {
            if (!isDestroyed && token == launchGeneration && attempt.pending()) {
                val resumed = runCatching { bridge.resumeReturningApp(app.component.flattenToString(),
                    app.user, requestTime, claim) }.getOrDefault(false)
                if (resumed || attempt.resumeHandled()) {
                    // Shell already owns the live task; a second LauncherApps request would
                    // replace this reversal with an unrelated platform transition.
                    main.removeCallbacks(deadline)
                    return@execute
                }
                // A forwarded tap uses an already published HOME tile. Do not rasterize
                // its icon again on the launch-critical IPC path. Normal taps can be
                // on library/alias entries that have not published artwork yet.
                if (!fromHomeTap && token == launchGeneration && attempt.pending()) runCatching {
                    val image=dev.ioncher.launcher.ui.IconArtwork.render(app.icon, resources)
                    try { bridge.setHomeIconArtwork(app.component.flattenToString(),image) }
                    finally { image.recycle() }
                }
                if (token == launchGeneration && attempt.pending()) runCatching { bridge.prepareLaunch(app.component.flattenToString(),
                    app.user, bounds, requestTime) }
            }
            // Admission and actual dispatch share the same worker. A newer request cannot
            // replace this ticket while the launch is waiting on another executor/main post.
            if (token == launchGeneration && attempt.dispatch()) {
                main.removeCallbacks(deadline)
                dispatchApp()
            } else if (token != launchGeneration) runCatching { bridge.cancelLaunch(requestTime) }
        }
    }
    private fun appMenu(app: AppEntry, anchor: View) {
        val shortcuts = runCatching {
            if (repository.launcherApps.hasShortcutHostPermission()) {
                repository.launcherApps.getShortcuts(
                    LauncherApps.ShortcutQuery().setPackage(app.component.packageName)
                        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), app.user
                ).orEmpty().filter { it.isEnabled }.take(5).mapNotNull { repository.shortcutEntry(it) }
            } else emptyList()
        }.getOrDefault(emptyList())
        iconMenu.show(anchor, app.label) {
            for (entry in shortcuts) {
                val icon = AppIconView(this@HomeActivity, entry.icon, app.work)
                val line = row(entry.label, icon) { launchShortcut(entry, icon, visibleIcon(anchor)) }
                line.setOnLongClickListener {
                    armDrag(line, icon, false) { slot -> changeShortcut(entry, true, slot) }
                    true
                }
            }
            if (shortcuts.isNotEmpty()) {
                item("Закрепить ярлык…", "plus") {
                    if (shortcuts.size == 1) showPlacement(shortcuts.first())
                    else iconMenu.show(anchor, "Выберите ярлык") {
                        shortcuts.forEach { entry ->
                            row(entry.label, AppIconView(this@HomeActivity, entry.icon, app.work)) { showPlacement(entry) }
                        }
                    }
                }
                divider()
            }
            val onHome = app.key in store.home
            item(if (onHome) "Убрать с рабочего стола" else "На рабочий стол", if (onHome) "close" else "home", onHome) {
                if (onHome) store.removeHome(app.key) else store.home.add(app.key)
                saveWorkspace()
            }
            item(if (app.key in store.dock) "Убрать из дока" else "В док", "plus") {
                if (!store.dock.remove(app.key)) {
                    if (store.dock.size >= 4) store.dock.removeAt(0)
                    store.dock.add(app.key)
                }
                saveWorkspace()
            }
            item("Создать папку с…", "grid") { createFolder(app) }
            item("Скрыть приложение", "close") { store.hidden.add(app.key); saveWorkspace() }
            item("О приложении", "info") {
                runCatching { repository.launcherApps.startAppDetailsActivity(app.component, app.user, null, null) }
                    .onFailure { toast("Нет доступа к настройкам приложения") }
            }
        }
    }
    private fun createFolder(app: AppEntry) {
        val others = apps.filter { it.key != app.key && it.key !in store.hidden }
        AlertDialog.Builder(this).setTitle("Второе приложение")
            .setItems(others.map { it.label }.toTypedArray()) { _, i ->
                val key = "folder:${UUID.randomUUID()}"
                store.folders[key] = mutableListOf(app.key, others[i].key)
                store.home.removeAll(setOf(app.key, others[i].key))
                store.home.add(key)
                saveWorkspace()
            }.show()
    }
    private fun animationSettings(): AlertDialog {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), 0)
        }
        val names = listOf("Зум обоев при открытии", "Зум обоев при закрытии", "Размытие фона", "Скорость анимаций")
        val sliders = mutableListOf<SeekBar>()
        val current = AnimationPreferences.current
        val values = listOf(current.openingZoom(), current.closingZoom(), current.blur(), current.speed())
        names.forEachIndexed { index, name ->
            val title = TextView(this).apply { textSize = 14f }
            fun describe(value: Int) = "$name: ${if (index < 2) "+" else ""}$value%"
            content.addView(title)
            val slider = SeekBar(this).apply {
                min = if (index == 3) AnimationSettings.MIN_SPEED else 0
                max = when (index) {
                    3 -> AnimationSettings.MAX_SPEED
                    2 -> AnimationSettings.MAX_BLUR
                    else -> AnimationSettings.MAX_ZOOM
                }
                progress = values[index]
                contentDescription = name
                title.text = describe(progress)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        title.text = describe(value)
                        if (fromUser) AnimationPreferences.update(AnimationSettings(sliders[0].progress,
                            sliders[1].progress, sliders[2].progress, sliders[3].progress))
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                })
            }
            sliders += slider
            content.addView(slider)
        }
        content.addView(TextView(this).apply {
            textSize = 12f
            text = if (BridgeState.systemUi != null) "Применяется к следующему переходу сразу, без перезапуска."
                else "Сохраняется сразу. Для системных анимаций нужен подключённый мост SystemUI."
        })
        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle("Анимации приложений").setView(scroll)
            .setPositiveButton("Готово", null).setNeutralButton("Сбросить", null).show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val defaults = AnimationSettings.DEFAULT
            listOf(defaults.openingZoom(), defaults.closingZoom(), defaults.blur(), defaults.speed())
                .forEachIndexed { i, value -> sliders[i].progress = value }
            AnimationPreferences.update(defaults)
        }
        return dialog
    }

    private fun settings() {
        val sheet = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFFF2F2F7.toInt(), 30)
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        panel.addView(View(this).apply { background = rounded(0xFFC7C7CC.toInt(), 3) },
            LinearLayout.LayoutParams(dp(34), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(18)
            })
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("Настройки", 30f, INK).apply {
            typeface = Typeface.DEFAULT_BOLD; letterSpacing = -.025f
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        heading.addView(iconButton("close", "Закрыть настройки", INK, 0xFFE4E4E9.toInt()) {
            sheet.dismiss()
        }, LinearLayout.LayoutParams(dp(36), dp(36)))
        panel.addView(heading)
        panel.addView(label("Ваш рабочий стол. Ваш ритм.", 14f, SECONDARY),
            LinearLayout.LayoutParams(-1, dp(34)))
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun group(title: String): LinearLayout {
            content.addView(label(title, 12f, SECONDARY).apply {
                letterSpacing = .045f
                setPadding(dp(14), dp(17), 0, dp(7))
            })
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, 17)
                clipToOutline = true
                content.addView(this)
            }
        }
        fun row(parent: LinearLayout, title: String, subtitle: String? = null,
                symbol: String, tint: Int, block: () -> Unit) {
            if (parent.childCount > 0) parent.addView(View(this).apply {
                setBackgroundColor(0xFFE5E5EA.toInt())
            }, LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(58) })
            val item = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = touchBackground(Color.TRANSPARENT, 10)
                isFocusable = true
                contentDescription = if (subtitle == null) title else "$title, $subtitle"
                setOnClickListener { sheet.dismiss(); block() }
            }
            item.addView(FrameLayout(this).apply {
                background = rounded(tint, 8)
                addView(SymbolView(this@HomeActivity, symbol),
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(31), dp(31)).apply { marginEnd = dp(13) })
            val text = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 16f, INK))
                if (subtitle != null) addView(label(subtitle, 12f, SECONDARY).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
            item.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(SymbolView(this, "chevron", 0xFFB4B4BC.toInt()),
                LinearLayout.LayoutParams(dp(16), dp(20)))
            parent.addView(item, LinearLayout.LayoutParams(-1, -2))
        }
        val appearance = group("РАБОЧИЙ СТОЛ")
        row(appearance, "Лаунчер по умолчанию", symbol = "home", tint = BLUE) {
                    val roles = getSystemService(RoleManager::class.java)
                    if (roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
                        !roles.isRoleHeld(RoleManager.ROLE_HOME))
                        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 10)
                    else toast("Ioncher уже выбран или роль HOME недоступна")
        }
        row(appearance, "Сетка приложений", "${store.columns} столбца", "grid", 0xFF5856D6.toInt()) {
            AlertDialog.Builder(this).setTitle("Сетка приложений")
                    .setItems(arrayOf("4", "5", "6")) { _, i ->
                        store.columns = i + 4; renderDesktop(); renderDrawer()
                    }.show()
        }
        row(appearance, "Обои", symbol = "photo", tint = 0xFFAF52DE.toInt()) {
            runCatching { startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                .onFailure { toast("Нет приложения выбора обоев") }
        }
        row(appearance, "Добавить виджет", symbol = "plus", tint = 0xFF34C759.toInt()) { pickWidget() }
        row(appearance, "Скрытые приложения", "Показать все · ${store.hidden.size}", "grid", 0xFFFF9500.toInt()) {
            store.hidden.clear(); saveWorkspace()
        }
        val system = group("СИСТЕМА И АНИМАЦИИ")
        row(system, "Анимации приложений", "Зум обоев, размытие и скорость", "spark", BLUE) {
            animationSettings()
        }
        row(system, "Недавние приложения", "История задач собственного Quickstep", "grid", BLUE) {
            val bridge = BridgeState.systemUi
            val active = android.os.SystemClock.uptimeMillis() - BridgeState.standaloneLastSeenUptime in 0..1500
            if (bridge != null && active) {
                closeDrawer(immediate = true)
                executor.execute { runCatching { bridge.showOverview() } }
            } else toast("Включи собственный Quickstep и дождись подключения")
        }
        val interactive = getSharedPreferences("workspace", MODE_PRIVATE)
            .getBoolean("interactive_recents_v5", true)
        val gestureStatus = when {
            !interactive -> "Штатные Android"
            BridgeState.quickstepConnected() -> "Ioncher · Quickstep подключён"
            else -> "Quickstep не подключён · жесты штатные"
        }
        row(system, "Системные жесты и недавние", gestureStatus,
            "spark", BLUE) {
            AlertDialog.Builder(this).setTitle("Системные жесты")
                .setMessage("Свайп вверх — домой, пауза — недавние, движение назад — возврат в приложение. " +
                    "Требуются мост LSPosed со scope SystemUI + com.android.launcher3 и жестовая навигация. " +
                    "Пока поддерживается только вертикальный жест из полноэкранного приложения. " +
                    "Режим проходит проверку на устройствах.")
                .setPositiveButton(if (interactive) "Выключить" else "Включить") { _, _ ->
                    getSharedPreferences("workspace", MODE_PRIVATE).edit()
                        .putBoolean("interactive_recents_v5", !interactive).apply()
                }.setNegativeButton("Отмена", null).show()
        }
        val standalone = getSharedPreferences("workspace", MODE_PRIVATE)
            .getBoolean("standalone_quickstep_v1", false)
        val standaloneActive = android.os.SystemClock.uptimeMillis() -
            BridgeState.standaloneLastSeenUptime in 0..1500
        row(system, "Собственный Quickstep", when {
            standaloneActive -> "Ввод принадлежит Ioncher"
            standalone -> "Запрошен · ожидание совместимого адаптера"
            else -> "Экспериментальный · выключен"
        }, "spark", BLUE) {
            AlertDialog.Builder(this).setTitle("Quickstep Ioncher")
                .setMessage("SystemUI создаёт собственные каналы ввода только после подтверждённого " +
                    "освобождения штатного Quickstep. Нужны оба scope LSPosed, Ioncher по умолчанию " +
                    "и включённые системные жесты. Пока: основной дисплей, портрет, один пользователь. " +
                    "Из HOME доступна история до 32 задач с превью и закрытием. Горизонтальный жест " +
                    "переключает приложения системным переходом; движение двух живых окон ещё в работе. " +
                    "Совместимость OEM и реальные жесты требуют проверки. " +
                    "Выключение завершает переход и возвращает штатные каналы; " +
                    "при неподтверждённом таймауте может потребоваться перезагрузка SystemUI.")
                .setPositiveButton(if (standalone) "Выключить" else "Включить") { _, _ ->
                    getSharedPreferences("workspace", MODE_PRIVATE).edit()
                        .putBoolean("standalone_quickstep_v1", !standalone).apply()
                }.setNegativeButton("Отмена", null).show()
        }
        row(system, "Мост SystemUI", "Состояние подключения", "info", BLUE) {
            AlertDialog.Builder(this).setTitle("SystemUI")
                    .setMessage("${BridgeState.status}\nПереходов: ${BridgeState.transitions}\n" +
                        "Quickstep: ${if (BridgeState.quickstepConnected()) "подключён" else "не подключён"}\n\n" +
                        "API ${android.os.Build.VERSION.SDK_INT}\n" +
                        "Системные жесты: ${if (interactive) "Ioncher запрошен" else "штатные Android"}.\n" +
                        "Протокол моста: ${Protocol.VERSION}.")
                    .setPositiveButton("OK", null).show()
        }
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        content.addView(label("Ioncher  $version\nСделано для вашего Android", 12f, SECONDARY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(20), 0, dp(4))
        })
        scroll.addView(content)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        sheet.setContentView(panel)
        sheet.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.25f)
            setGravity(Gravity.BOTTOM)
        }
        sheet.show()
        sheet.window?.setLayout(-1, (resources.displayMetrics.heightPixels * .86f).toInt())
    }
    private fun openDrawer() {
        drawerOpen = true
        desktop.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        drawer.visibility = View.VISIBLE
        spring.animateTo(1f)
    }
    private fun closeDrawer(immediate: Boolean = false) {
        if (!::spring.isInitialized) return
        if (!drawerOpen && drawer.visibility != View.VISIBLE && root.progress == 0f) return
        drawerOpen = false
        desktop.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        search.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        if (immediate) spring.snap(0f) else spring.animateTo(0f)
    }
    private fun saveWorkspace() { closeFolder(); store.save(); renderDesktop(); renderDrawer() }
    private fun pickWidget() {
        val providers = AppWidgetManager.getInstance(this).installedProviders
            .sortedBy { it.loadLabel(packageManager) }
        AlertDialog.Builder(this).setTitle("Виджеты")
            .setItems(providers.map { it.loadLabel(packageManager) }.toTypedArray()) { _, i ->
                val info = providers[i]
                pendingWidget = widgetHost.allocateAppWidgetId()
                val manager = AppWidgetManager.getInstance(this)
                if (manager.bindAppWidgetIdIfAllowed(pendingWidget, info.profile, info.provider, null)) {
                    configureWidget(info)
                } else {
                    runCatching {
                        startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidget)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), 20)
                    }.onFailure { cancelWidget(); toast("Не удалось запросить разрешение на виджет") }
                }
            }.setNegativeButton("Отмена", null).show()
    }
    private fun configureWidget(info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            runCatching {
                widgetHost.startAppWidgetConfigureActivityForResult(this, pendingWidget, 0, 21, null)
            }.onFailure { cancelWidget(); toast("Настройка виджета недоступна") }
        } else commitWidget()
    }
    private fun commitWidget() { pendingWidget = -1; renderDesktop() }
    private fun cancelWidget() {
        if (pendingWidget >= 0) widgetHost.deleteAppWidgetId(pendingWidget)
        pendingWidget = -1
    }
    @Deprecated("Platform widget consent uses activity results")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10 && resultCode == RESULT_OK) reload()
        if (requestCode !in 20..21 || pendingWidget < 0) return
        if (resultCode != RESULT_OK) { cancelWidget(); return }
        if (requestCode == 20) {
            val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingWidget)
            if (info == null) cancelWidget() else configureWidget(info)
        } else commitWidget()
    }
    private fun addWidgets(container: LinearLayout) {
        val manager = AppWidgetManager.getInstance(this)
        for (id in widgetHost.appWidgetIds) {
            if (id == pendingWidget) continue
            val info = manager.getAppWidgetInfo(id) ?: continue
            val widget = widgetHost.createView(this, id, info)
            val height = info.minHeight.coerceAtLeast(dp(96)).coerceAtMost(dp(320))
            val widthDp = (resources.displayMetrics.widthPixels - dp(48)) / resources.displayMetrics.density
            val heightDp = height / resources.displayMetrics.density
            widget.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
            container.addView(widget, LinearLayout.LayoutParams(-1, height))
            container.addView(action("Убрать: ${info.loadLabel(packageManager)}") {
                widgetHost.deleteAppWidgetId(id); renderDesktop()
            })
        }
    }
    private fun label(text: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private fun action(text: String, description: String = text, block: () -> Unit) =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minHeight = dp(48)
            setTextColor(Color.WHITE)
            isFocusable = true
            background = touchBackground(0x22FFFFFF, 15)
            setOnClickListener { block() }
        }
    private fun iconButton(symbol: String, description: String, color: Int, fill: Int,
                           block: () -> Unit) = FrameLayout(this).apply {
        background = touchBackground(fill, 20)
        contentDescription = description
        isFocusable = true
        addView(SymbolView(this@HomeActivity, symbol, color),
            FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
        setOnClickListener { block() }
    }
    private fun touchBackground(fill: Int, radius: Int) = RippleDrawable(
        ColorStateList.valueOf(if (fill == Color.WHITE) 0x10000000 else 0x25FFFFFF),
        rounded(fill, radius), rounded(Color.WHITE, radius))
    private fun glass(fill: Int, radius: Int) = rounded(fill, radius).apply {
        setStroke(dp(1), 0x33FFFFFF)
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    companion object {
        private const val INK = 0xFF1C1C1E.toInt()
        private const val SECONDARY = 0xFF7C7C86.toInt()
        private const val BLUE = 0xFF007AFF.toInt()
    }
}
