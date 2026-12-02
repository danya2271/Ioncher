package dev.ioncher.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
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
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.ioncher.launcher.bridge.BridgeState
import dev.ioncher.launcher.model.AppEntry
import dev.ioncher.launcher.model.AppRepository
import dev.ioncher.launcher.model.WorkspaceStore
import dev.ioncher.launcher.motion.NativeSpring
import dev.ioncher.launcher.motion.HomeSurfaceAnimator
import dev.ioncher.launcher.ui.NativeBackdrop
import dev.ioncher.launcher.ui.DrawerGestureLayout
import dev.ioncher.launcher.ui.AppIconView
import dev.ioncher.launcher.ui.SymbolView
import java.text.DateFormat
import java.util.Date
import java.text.SimpleDateFormat
import java.util.Locale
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
    private lateinit var backdrop: NativeBackdrop
    private lateinit var spring: NativeSpring
    private lateinit var widgetHost: AppWidgetHost
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var apps = emptyList<AppEntry>()
    private var drawerOpen = false
    private var pendingWidget = -1
    private val iconViews = LinkedHashMap<String, View>()
    private val back = OnBackInvokedCallback { closeDrawer() }
    private val callbacks = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        repository = AppRepository(this)
        store = WorkspaceStore(this)
        widgetHost = AppWidgetHost(this, 0x494F)
        pendingWidget = savedInstanceState?.getInt("pendingWidget", -1) ?: -1
        root = DrawerGestureLayout(this)
        backdrop = NativeBackdrop(this)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        desktop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(12))
            setOnLongClickListener { settings(); true }
        }
        root.addView(desktop, FrameLayout.LayoutParams(-1, -1))
        buildDrawer()
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            desktop.setPadding(dp(22) + bars.left, dp(8) + bars.top,
                dp(22) + bars.right, dp(12) + bars.bottom)
            drawer.setPadding(dp(22) + bars.left, dp(12) + bars.top,
                dp(22) + bars.right, dp(12) + maxOf(bars.bottom, ime.bottom))
            insets
        }
        spring = NativeSpring { value ->
            root.progress = value
            drawer.translationY = (1f - value) * root.height
            val fraction = value.coerceIn(0f, 1f)
            desktop.alpha = 1f - fraction * 0.65f
            desktop.scaleX = 1f - fraction * 0.045f
            desktop.scaleY = desktop.scaleX
            // SurfaceView content itself is never blurred/copied each frame.
            if (!drawerOpen && value == 0f) drawer.visibility = View.GONE
        }
        root.canSwipe = { downY, dy ->
            if (drawerOpen) dy > 0 && !search.hasFocus() && !drawerScroll.canScrollVertically(-1)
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
        repository.launcherApps.registerCallback(callbacks, main)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        renderDesktop()
        HomeSurfaceAnimator.target = { packageName ->
            val view = iconViews[packageName]
            if (view != null && view.isShown && !drawerOpen) {
                val xy = IntArray(2)
                view.getLocationOnScreen(xy)
                Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
            } else null
        }
        reload()
    }
    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
    }
    override fun onResume() {
        super.onResume()
        backdrop.onResume()
        HomeSurfaceAnimator.foreground = true
    }
    override fun onPause() {
        HomeSurfaceAnimator.foreground = false
        closeDrawer()
        backdrop.onPause()
        super.onPause()
    }
    override fun onStop() {
        widgetHost.stopListening()
        super.onStop()
    }
    override fun onDestroy() {
        generation++
        repository.launcherApps.unregisterCallback(callbacks)
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        spring.close()
        HomeSurfaceAnimator.target = null
        executor.shutdownNow()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pendingWidget", pendingWidget)
        super.onSaveInstanceState(outState)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        closeDrawer()
        store.page = 0
        renderDesktop()
    }
    private fun reload() {
        if (isDestroyed) return
        val token = ++generation
        executor.execute {
            val loaded = runCatching { repository.load() }
            main.post {
                if (isDestroyed || token != generation) return@post
                loaded.onSuccess {
                    apps = it
                    store.initialize(it)
                    renderDesktop()
                    renderDrawer()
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
    private fun renderDesktop() {
        iconViews.clear()
        desktop.removeAllViews()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("Ioncher", 15f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            alpha = .9f; letterSpacing = .02f
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(iconButton("grid", "Настройки", Color.WHITE, 0x22FFFFFF) { settings() },
            LinearLayout.LayoutParams(dp(36), dp(36)))
        desktop.addView(header, LinearLayout.LayoutParams(-1, dp(40)))
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(4))
        }
        addOverview(content)
        addWidgets(content)
        val grid = GridLayout(this).apply { columnCount = store.columns }
        val count = ((store.home.size + store.pageSize - 1) / store.pageSize).coerceAtLeast(1)
        store.page = store.page.coerceIn(0, count - 1)
        for (key in store.home.drop(store.page * store.pageSize).take(store.pageSize)) {
            if (key.startsWith("folder:")) {
                addTile(grid, folderTile(key), store.columns)
            } else {
                apps.find { it.key == key && it.key !in store.hidden }?.let {
                    addTile(grid, appTile(it, trackIcon = true), store.columns)
                }
            }
        }
        completeGrid(grid)
        content.addView(grid)
        if (apps.isEmpty()) content.addView(label("Загрузка приложений…", 16f))
        content.setOnLongClickListener { settings(); true }
        scroll.addView(content)
        desktop.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val navigation = LinearLayout(this).apply { gravity = Gravity.CENTER }
        if (count > 1) repeat(count) { page ->
            val dot = FrameLayout(this).apply {
                contentDescription = "Страница ${page + 1} из $count"
                isSelected = page == store.page
                isFocusable = true
                background = touchBackground(Color.TRANSPARENT, 20)
                addView(View(this@HomeActivity).apply {
                    background = rounded(if (page == store.page) Color.WHITE else 0x66FFFFFF, 4)
                }, FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER))
                setOnClickListener { store.page = page; renderDesktop() }
            }
            navigation.addView(dot, LinearLayout.LayoutParams(dp(32), dp(32)))
        }
        if (count > 1) desktop.addView(navigation, LinearLayout.LayoutParams(-1, dp(30)))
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
        }
        desktop.addView(searchPill, LinearLayout.LayoutParams(-2, dp(36)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(5); bottomMargin = dp(14)
        })
        val dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = glass(0x55E9EAFF, 30)
            setPadding(dp(7), dp(10), dp(7), dp(10))
        }
        store.dock.take(4).forEach { key ->
            apps.find { it.key == key && it.key !in store.hidden }?.let {
                dock.addView(appTile(it, compact = true, trackIcon = true), LinearLayout.LayoutParams(0, dp(64), 1f))
            }
        }
        desktop.addView(dock, LinearLayout.LayoutParams(-1, dp(84)))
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
    private fun addOverview(container: LinearLayout) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val now = Date()
        val calendar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = touchBackground(0xF5FFFFFF.toInt(), 24)
            isFocusable = true
            contentDescription = DateFormat.getDateInstance(DateFormat.FULL).format(now)
            addView(label(SimpleDateFormat("EEEE", Locale.getDefault()).format(now)
                .replaceFirstChar { it.uppercase() }, 12f, 0xFFFF3B30.toInt()).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
            })
            addView(label(SimpleDateFormat("d", Locale.getDefault()).format(now), 48f, INK).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(label(SimpleDateFormat("LLLL", Locale.getDefault()).format(now)
                .replaceFirstChar { it.uppercase() }, 13f, SECONDARY))
            setOnClickListener {
                runCatching { startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_CALENDAR)) }.onFailure { toast(contentDescription.toString()) }
            }
            setOnLongClickListener { pickWidget(); true }
        }
        row.addView(calendar, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(12) })
        val library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF),
                GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xDD505CB5.toInt(), 0xCC303C87.toInt())).apply {
                    cornerRadius = dp(24).toFloat()
                }, rounded(Color.WHITE, 24))
            isFocusable = true
            contentDescription = "Открыть библиотеку приложений"
            val miniatures = LinearLayout(this@HomeActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            apps.filter { it.key !in store.hidden }.take(3).forEach { app ->
                miniatures.addView(AppIconView(this@HomeActivity, app.icon, app.work),
                    LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(5) })
            }
            if (miniatures.childCount == 0) miniatures.addView(SymbolView(this@HomeActivity, "grid"),
                LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(miniatures, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(label("Библиотека", 17f).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
            })
            addView(label("Все приложения", 12f, 0xCCFFFFFF.toInt()),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
            setOnClickListener { openDrawer() }
            setOnLongClickListener { settings(); true }
        }
        row.addView(library, LinearLayout.LayoutParams(0, -1, 1f))
        container.addView(row, LinearLayout.LayoutParams(-1, dp(126)).apply { bottomMargin = dp(16) })
    }
    private fun appTile(app: AppEntry, compact: Boolean = false, trackIcon: Boolean = false,
                        onLight: Boolean = false): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(if (compact) 2 else 6), dp(2), dp(3))
            isFocusable = true
            contentDescription = app.label + if (app.work) ", рабочий профиль" else ""
            setOnClickListener { launch(app) }
            setOnLongClickListener { appMenu(app); true }
            background = touchBackground(Color.TRANSPARENT, 18)
        }
        val icon = AppIconView(this, app.icon, app.work)
        if (trackIcon && app.user == android.os.Process.myUserHandle())
            iconViews[app.component.packageName] = icon
        val size = if (store.columns >= 6) 42 else if (store.columns == 5) 50 else 58
        tile.addView(icon, LinearLayout.LayoutParams(dp(size), dp(size)))
        if (!compact) tile.addView(label(app.label, 11.5f, if (onLight) INK else Color.WHITE).apply {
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
                    preview.addView(AppIconView(this@HomeActivity, app.icon, app.work),
                        GridLayout.LayoutParams(GridLayout.spec(index / 3), GridLayout.spec(index % 3)).apply {
                            width = dp(13); height = dp(13); setMargins(dp(1), dp(1), dp(1), dp(1))
                        })
                }
            addView(preview, LinearLayout.LayoutParams(dp(58), dp(58)))
            addView(label("Папка", 11.5f).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, dp(24)))
            setOnClickListener {
                val entries = members.mapNotNull { k -> apps.find { it.key == k && k !in store.hidden } }
                val dialog = Dialog(this@HomeActivity)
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
                    val tile = appTile(app, onLight = true)
                    tile.setOnClickListener { dialog.dismiss(); launch(app) }
                    addTile(grid, tile, 3)
                }
                completeGrid(grid)
                panel.addView(ScrollView(this@HomeActivity).apply { addView(grid) },
                    LinearLayout.LayoutParams(-1, 0, 1f))
                panel.addView(action("Разобрать папку") {
                        dialog.dismiss()
                        store.home.remove(key)
                        store.home.addAll(members)
                        store.folders.remove(key)
                        saveWorkspace()
                    }.apply { setTextColor(BLUE) }, LinearLayout.LayoutParams(-1, dp(48)))
                dialog.setContentView(panel)
                dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
                dialog.show()
                dialog.window?.setLayout((resources.displayMetrics.widthPixels * .88f).toInt(),
                    (dp(160) + dp(98) * ((entries.size + 2) / 3)).coerceAtMost(
                        (resources.displayMetrics.heightPixels * .7f).toInt()))
            }
        }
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
    private fun launch(app: AppEntry) {
        closeDrawer()
        try { repository.launcherApps.startMainActivity(app.component, app.user, null, null) }
        catch (_: RuntimeException) { toast("Приложение недоступно или профиль заблокирован") }
    }
    private fun appMenu(app: AppEntry) {
        val shortcuts = runCatching {
            if (repository.launcherApps.hasShortcutHostPermission()) {
                repository.launcherApps.getShortcuts(
                    LauncherApps.ShortcutQuery().setPackage(app.component.packageName)
                        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST), app.user
                )?.take(5).orEmpty()
            } else emptyList()
        }.getOrDefault(emptyList<ShortcutInfo>())
        val options = mutableListOf(
            if (app.key in store.home) "Убрать с рабочего стола" else "На рабочий стол",
            if (app.key in store.dock) "Убрать из дока" else "В док",
            "Создать папку с…", "Скрыть приложение", "О приложении",
        )
        options.addAll(shortcuts.map { it.shortLabel.toString() })
        AlertDialog.Builder(this).setTitle(app.label).setItems(options.toTypedArray()) { _, which ->
            when (which) {
                0 -> {
                    if (!store.home.remove(app.key)) store.home.add(app.key)
                    saveWorkspace()
                }
                1 -> {
                    if (!store.dock.remove(app.key)) {
                        if (store.dock.size >= 4) store.dock.removeAt(0)
                        store.dock.add(app.key)
                    }
                    saveWorkspace()
                }
                2 -> {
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
                3 -> { store.hidden.add(app.key); saveWorkspace() }
                4 -> runCatching {
                    repository.launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
                }.onFailure { toast("Нет доступа к настройкам приложения") }
                else -> runCatching {
                    repository.launcherApps.startShortcut(shortcuts[which - 5], null, null)
                }.onFailure { toast("Ярлык недоступен") }
            }
        }.show()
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
        row(system, "Мост SystemUI", "Состояние подключения", "info", BLUE) {
            AlertDialog.Builder(this).setTitle("SystemUI")
                    .setMessage("${BridgeState.status}\nПереходов: ${BridgeState.transitions}\n\n" +
                        "API ${android.os.Build.VERSION.SDK_INT}\n" +
                        "Интерактивный системный свайп и Recents пока не заменяются.")
                    .setPositiveButton("OK", null).show()
        }
        val experimental = getSharedPreferences("workspace", MODE_PRIVATE).getBoolean("experimental_home", false)
        row(system, "Анимация HOME", if (experimental) "Эксперимент · включено" else "Эксперимент · выключено",
            "spark", 0xFFFF2D55.toInt()) {
                    val prefs = getSharedPreferences("workspace", MODE_PRIVATE)
                    val enabled = prefs.getBoolean("experimental_home", false)
                    AlertDialog.Builder(this).setTitle("HOME · эксперимент")
                        .setMessage("${if (enabled) "Включено" else "Выключено"}. Анимация одиночного окна " +
                            "к иконке после возврата HOME. Нужен LSPosed. На реальном устройстве не проверено; " +
                            "движение за пальцем и Recents ещё не реализованы.")
                        .setPositiveButton(if (enabled) "Выключить" else "Включить") { _, _ ->
                            prefs.edit().putBoolean("experimental_home", !enabled).apply()
                        }.setNegativeButton("Отмена", null).show()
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
    private fun closeDrawer() {
        if (!::spring.isInitialized) return
        drawerOpen = false
        desktop.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        search.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        spring.animateTo(0f)
    }
    private fun saveWorkspace() { store.save(); renderDesktop(); renderDrawer() }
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
