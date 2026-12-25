package dev.ioncher.launcher.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class WorkspaceStore(context: Context) {
    private val prefs = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
    var columns: Int
        get() = prefs.getInt("columns", 4).coerceIn(4, 6)
        set(value) { prefs.edit().putInt("columns", value.coerceIn(4, 6)).apply() }
    var page: Int = 0
    var rows: Int = 5
    val pageSize get() = columns * rows
    var home: MutableList<String> = readList("home")
    var dock: MutableList<String> = readList("dock")
    var hidden: MutableList<String> = readList("hidden")
    val folders = LinkedHashMap<String, MutableList<String>>()
    init {
        runCatching {
            val obj = JSONObject(prefs.getString("folders", "{}")!!)
            obj.keys().forEach { key -> folders[key] = values(obj.getJSONArray(key)) }
        }
    }
    fun initialize(apps: List<AppEntry>) {
        if (!prefs.getBoolean("initialized", false) && apps.isNotEmpty()) {
            home.addAll(apps.take(16).map { it.key })
            dock.addAll(apps.take(4).map { it.key })
            prefs.edit().putBoolean("initialized", true).apply()
            save()
        }
    }
    // A background pin operation may outlive its original HOME instance.
    fun observeHome(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)
    fun stopObservingHome(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    fun refreshHome(): Boolean {
        val current = readList("home")
        if (home == current) return false
        home = current
        return true
    }
    fun canPlaceShortcut(shortcut: ShortcutKey) = shortcut.key in home ||
        WorkspacePlacement.EMPTY in home || home.size < 4096
    fun placeShortcut(shortcut: ShortcutKey): Boolean {
        if (shortcut.key in home) return true
        if (!canPlaceShortcut(shortcut)) return false
        val cell = home.indexOf(WorkspacePlacement.EMPTY).takeIf { it >= 0 } ?: home.size
        home = WorkspacePlacement.place(home, shortcut.key, cell).toMutableList()
        saveHome()
        return true
    }
    /** Additive repair: never delete or reuse an unavailable profile's reserved cell. */
    fun restoreMissingPins(pins: Collection<ShortcutKey>) {
        if (pins.isEmpty()) return
        val known = home.toHashSet()
        var next = 0
        var changed = false
        for (pin in pins) {
            val key = pin.key
            if (!known.add(key)) continue
            while (next < home.size && home[next] != WorkspacePlacement.EMPTY) next++
            if (next >= 4096) break
            if (next == home.size) home.add(key) else home[next] = key
            changed = true
        }
        if (changed) saveHome()
    }
    fun placeVisible(visible: List<String>, key: String, cell: Int, folder: String? = null): Boolean {
        if (cell !in 0..4095 || visible.size > 4096 ||
            (key !in visible && visible.size == 4096 && WorkspacePlacement.EMPTY !in visible)) return false
        val members = folder?.let { folders[it] ?: return false }
        if (members != null && (key !in members || folder !in visible)) return false
        val shown = visible.toHashSet()
        // Preserve unavailable/hidden keys outside the rendered grid instead of deleting them on drop.
        val retained = home.filter { it !in shown && it != key }
        val placed = WorkspacePlacement.place(visible, key, cell).toMutableList()
        if (folder != null && members != null) {
            members.remove(key)
            if (members.size <= 1) {
                val remaining = members.firstOrNull()
                placed[placed.indexOf(folder)] = remaining?.takeUnless { it in placed } ?: WorkspacePlacement.EMPTY
                folders.remove(folder)
            }
        }
        home = placed.apply { addAll(retained) }
        return true
    }
    fun removeHome(key: String) {
        val index = home.indexOf(key)
        if (index >= 0) home[index] = WorkspacePlacement.EMPTY
        while (home.lastOrNull() == WorkspacePlacement.EMPTY) home.removeAt(home.lastIndex)
    }
    fun removeShortcut(shortcut: ShortcutKey) = removeShortcuts { it == shortcut }
    fun removePackageShortcuts(packageName: String, serial: Long) = removeShortcuts {
        it.packageName == packageName && it.serial == serial
    }
    private fun removeShortcuts(matches: (ShortcutKey) -> Boolean) {
        var changed = false
        for (cell in home.indices) {
            val key = ShortcutKey.parse(home[cell]) ?: continue
            if (matches(key)) { home[cell] = WorkspacePlacement.EMPTY; changed = true }
        }
        if (!changed) return
        while (home.lastOrNull() == WorkspacePlacement.EMPTY) home.removeAt(home.lastIndex)
        saveHome()
    }
    private fun saveHome() { prefs.edit().putString("home", JSONArray(home).toString()).apply() }
    fun save() {
        val obj = JSONObject()
        folders.forEach { (key, contents) -> obj.put(key, JSONArray(contents)) }
        prefs.edit().putString("home", JSONArray(home).toString())
            .putString("dock", JSONArray(dock).toString())
            .putString("hidden", JSONArray(hidden).toString())
            .putString("folders", obj.toString()).apply()
    }
    private fun readList(key: String): MutableList<String> =
        runCatching { values(JSONArray(prefs.getString(key, "[]")!!)) }.getOrDefault(mutableListOf())
    private fun values(array: JSONArray) = MutableList(array.length()) { array.getString(it) }
}
