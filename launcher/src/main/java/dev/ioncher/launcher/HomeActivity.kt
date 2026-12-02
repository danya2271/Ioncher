package dev.ioncher.launcher

import android.app.Activity
import android.app.AlertDialog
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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.util.SizeF
import android.view.Gravity
import android.view.View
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
import java.text.DateFormat
import java.util.Date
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
        repository = AppRepository(this)
        store = WorkspaceStore(this)
        widgetHost = AppWidgetHost(this, 0x494F)
        pendingWidget = savedInstanceState?.getInt("pendingWidget", -1) ?: -1
        root = DrawerGestureLayout(this)
        backdrop = NativeBackdrop(this)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        desktop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        root.addView(desktop, FrameLayout.LayoutParams(-1, -1))
        buildDrawer()
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.ime())
            desktop.setPadding(dp(20) + bars.left, dp(12) + bars.top,
                dp(20) + bars.right, dp(8) + bars.bottom)
            drawer.setPadding(dp(20) + bars.left, dp(12) + bars.top,
                dp(20) + bars.right, dp(8) + bars.bottom)
            insets
        }
        spring = NativeSpring { value ->
            root.progress = value
            drawer.translationY = (1f - value) * root.height
            desktop.alpha = 1f - value.coerceIn(0f, 1f) * 0.55f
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
            background = rounded(0xF018293B.toInt(), 28)
            visibility = View.GONE
            elevation = dp(8).toFloat()
        }
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("Библиотека", 26f), LinearLayout.LayoutParams(0, dp(54), 1f))
        heading.addView(action("Закрыть") { closeDrawer() })
        drawer.addView(heading)
        search = EditText(this).apply {
            hint = "Поиск приложений"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFFA8BACC.toInt())
            setPadding(dp(16), 0, dp(16), 0)
            background = rounded(0x443B5974, 18)
        }
        drawer.addView(search, LinearLayout.LayoutParams(-1, dp(52)))
        drawerGrid = GridLayout(this)
        drawerScroll = ScrollView(this).apply {
            isFillViewport = false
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
        val title = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Ioncher", 32f).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(label(DateFormat.getDateInstance(DateFormat.LONG).format(Date()), 13f))
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(86), 1f))
        header.addView(action("⚙", "Настройки") { settings() })
        desktop.addView(header)
        desktop.addView(action("Поиск · Библиотека") { openDrawer() },
            LinearLayout.LayoutParams(-1, dp(48)))
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
        content.addView(action("＋ Виджет") { pickWidget() })
        if (apps.isEmpty()) content.addView(label("Загрузка приложений…", 16f))
        content.setOnLongClickListener { settings(); true }
        scroll.addView(content)
        desktop.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val navigation = LinearLayout(this).apply { gravity = Gravity.CENTER }
        navigation.addView(action("‹", "Предыдущая страница") {
            store.page = (store.page - 1).coerceAtLeast(0); renderDesktop()
        })
        navigation.addView(label("${store.page + 1} / $count", 14f))
        navigation.addView(action("›", "Следующая страница") {
            store.page = (store.page + 1).coerceAtMost(count - 1); renderDesktop()
        })
        desktop.addView(navigation)
        val dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = rounded(0x443C6478, 28)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        store.dock.take(4).forEach { key ->
            apps.find { it.key == key && it.key !in store.hidden }?.let {
                dock.addView(appTile(it, compact = true, trackIcon = true), LinearLayout.LayoutParams(0, dp(84), 1f))
            }
        }
        desktop.addView(dock, LinearLayout.LayoutParams(-1, dp(96)))
        desktop.addView(action("Все приложения ↑") { openDrawer() },
            LinearLayout.LayoutParams(-1, dp(48)))
    }
    private fun renderDrawer() {
        if (!::drawerGrid.isInitialized) return
        drawerGrid.removeAllViews()
        drawerGrid.columnCount = store.columns
        val query = search.text.toString().trim()
        apps.filter { it.key !in store.hidden && it.label.contains(query, ignoreCase = true) }
            .forEach { addTile(drawerGrid, appTile(it), store.columns) }
        completeGrid(drawerGrid)
    }
    private fun appTile(app: AppEntry, compact: Boolean = false, trackIcon: Boolean = false): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(6))
            isFocusable = true
            contentDescription = app.label + if (app.work) ", рабочий профиль" else ""
            setOnClickListener { launch(app) }
            setOnLongClickListener { appMenu(app); true }
            background = rounded(0x08FFFFFF, 18)
        }
        val icon = ImageView(this).apply {
            setImageDrawable(app.icon.constantState?.newDrawable(resources)?.mutate() ?: app.icon)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (trackIcon && app.user == android.os.Process.myUserHandle())
            iconViews[app.component.packageName] = icon
        tile.addView(icon, LinearLayout.LayoutParams(dp(if (compact) 48 else 56), dp(if (compact) 48 else 56)))
        tile.addView(label(app.label, 11f).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, dp(30)))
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
            addView(label("▦", 42f).apply { gravity = Gravity.CENTER })
            addView(label("Папка", 12f))
            setOnClickListener {
                val entries = members.mapNotNull { k -> apps.find { it.key == k && k !in store.hidden } }
                AlertDialog.Builder(this@HomeActivity).setTitle("Папка")
                    .setItems(entries.map { it.label }.toTypedArray()) { _, i -> launch(entries[i]) }
                    .setNeutralButton("Разобрать") { _, _ ->
                        store.home.remove(key)
                        store.home.addAll(members)
                        store.folders.remove(key)
                        saveWorkspace()
                    }.show()
            }
        }
    }
    private fun addTile(grid: GridLayout, tile: View, columns: Int) {
        val index = grid.childCount
        grid.addView(tile, GridLayout.LayoutParams(
            GridLayout.spec(index / columns),
            GridLayout.spec(index % columns, 1f),
        ).apply {
            width = 0; height = dp(112)
            setMargins(dp(2), dp(3), dp(2), dp(3))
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
        val options = arrayOf("Лаунчер по умолчанию", "Сетка: ${store.columns} столбца",
            "Показать скрытые приложения", "Обои", "Диагностика моста", "Экспериментальная анимация HOME")
        AlertDialog.Builder(this).setTitle("Ioncher · 0.1").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    val roles = getSystemService(RoleManager::class.java)
                    if (roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
                        !roles.isRoleHeld(RoleManager.ROLE_HOME))
                        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 10)
                    else toast("Ioncher уже выбран или роль HOME недоступна")
                }
                1 -> AlertDialog.Builder(this).setTitle("Столбцы")
                    .setItems(arrayOf("4", "5", "6")) { _, i ->
                        store.columns = i + 4; renderDesktop(); renderDrawer()
                    }.show()
                2 -> { store.hidden.clear(); saveWorkspace() }
                3 -> runCatching {
                    startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
                }.onFailure { toast("Нет приложения выбора обоев") }
                4 -> AlertDialog.Builder(this).setTitle("SystemUI")
                    .setMessage("${BridgeState.status}\nПереходов: ${BridgeState.transitions}\n\n" +
                        "API ${android.os.Build.VERSION.SDK_INT}\n" +
                        "Интерактивный системный свайп и Recents пока не заменяются.")
                    .setPositiveButton("OK", null).show()
                5 -> {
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
            }
        }.show()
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
    private fun label(text: String, size: Float) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(Color.WHITE)
    }
    private fun action(text: String, description: String = text, block: () -> Unit) =
        Button(this).apply {
            this.text = text
            contentDescription = description
            isAllCaps = false
            minHeight = dp(48)
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(0x224F7288)
            setOnClickListener { block() }
        }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
