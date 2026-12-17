package dev.ioncher.launcher.model

/** Persist only the launcher identity, never an app-supplied Intent or a profile handle. */
data class ShortcutKey(val serial: Long, val packageName: String, val id: String) {
    init {
        require(serial >= 0 && packageName.length in 1..256 && ':' !in packageName && id.length in 1..1024)
    }
    val key get() = "shortcut:$serial:$packageName:$id"

    companion object {
        const val PREFIX = "shortcut:"
        fun parse(key: String): ShortcutKey? {
            if (!key.startsWith(PREFIX) || key.length > 1320) return null
            // Shortcut IDs are opaque and may themselves contain colons.
            val parts = key.split(':', limit = 4)
            if (parts.size != 4) return null
            val serial = parts[1].toLongOrNull() ?: return null
            return runCatching { ShortcutKey(serial, parts[2], parts[3]) }.getOrNull()
        }
    }
}
