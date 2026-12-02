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
