package dev.ioncher.launcher.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import java.text.Collator

data class AppEntry(
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val icon: Drawable,
    val work: Boolean,
)

data class ShortcutEntry(
    val identity: ShortcutKey,
    val label: String,
    val user: UserHandle,
    val icon: Drawable,
    val enabled: Boolean,
) {
    val iconKey = dev.ioncher.bridge.ShortcutIcon.key(identity.key)
}

class AppRepository(private val context: Context) {
    val launcherApps: LauncherApps = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    // Called on an executor: labels and badged icons may involve disk/Binder work.
    fun load(): List<AppEntry> {
        val result = ArrayList<AppEntry>()
        for (user in launcherApps.profiles) {
            // Keep normal HOME enumeration available if an OEM lacks launcher user metadata.
            if (Build.VERSION.SDK_INT >= 35 && runCatching { launcherApps.getLauncherUserInfo(user)?.userType }
                    .getOrNull() == "android.os.usertype.profile.PRIVATE") continue
            val serial = users.getSerialNumberForUser(user)
            val activities = try { launcherApps.getActivityList(null, user) }
                catch (_: SecurityException) { continue }
            for (info in activities) {
                if (info.componentName.packageName == context.packageName) continue
                result += AppEntry(
                    "$serial:${info.componentName.flattenToString()}", info.label.toString(),
                    info.componentName, user,
                    info.getBadgedIcon(context.resources.displayMetrics.densityDpi),
                    user != Process.myUserHandle(),
                )
            }
        }
        val collator = Collator.getInstance()
        return result.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    // Private Space needs a dedicated unlock/visibility UX, including for pinned tiles.
    fun profileSerial(user: UserHandle): Long? {
        if (Build.VERSION.SDK_INT >= 35) {
            val type = runCatching { launcherApps.getLauncherUserInfo(user)?.userType }.getOrNull()
                ?: if (user == Process.myUserHandle()) null else return null
            if (type == "android.os.usertype.profile.PRIVATE") return null
        }
        return users.getSerialNumberForUser(user).takeIf { it >= 0 }
    }
    fun shortcutEntry(info: ShortcutInfo): ShortcutEntry? {
        val user = info.userHandle
        if (user !in launcherApps.profiles) return null
        val serial = profileSerial(user) ?: return null
        val key = ShortcutKey(serial, info.`package`, info.id)
        val icon = runCatching {
            launcherApps.getShortcutBadgedIconDrawable(info, context.resources.displayMetrics.densityDpi)
        }.getOrNull() ?: runCatching {
            val app = launcherApps.getApplicationInfo(key.packageName, 0, user)
            context.packageManager.getUserBadgedIcon(app.loadIcon(context.packageManager), user)
        }.getOrNull() ?: context.packageManager.defaultActivityIcon
        val label = info.shortLabel?.toString()?.take(160)?.takeIf { it.isNotBlank() } ?: key.packageName
        return ShortcutEntry(key, label, user, icon, info.isEnabled)
    }
    private fun pinned(user: UserHandle, pkg: String? = null): List<ShortcutInfo>? {
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        if (pkg != null) query.setPackage(pkg)
        return launcherApps.getShortcuts(query, user)
    }
    /** Android may have committed the pin before HOME saved its workspace. Query only
     * this launcher's pins (not FLAG_MATCH_PINNED_BY_ANY_LAUNCHER), even on an empty grid. */
    fun loadPinned(): Map<String, ShortcutEntry> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyMap()
        val result = mutableMapOf<String, ShortcutEntry>()
        for (user in launcherApps.profiles) {
            val serial = runCatching { profileSerial(user) }.getOrNull() ?: continue
            // A locked profile must not prevent the rest of HOME from loading.
            for (info in runCatching { pinned(user) }.getOrNull().orEmpty()) {
                if (result.size >= 4096) return result
                if (!info.isPinned || info.userHandle != user) continue
                val entry = runCatching { shortcutEntry(info) }.getOrNull() ?: continue
                if (entry.identity.serial == serial) result[entry.identity.key] = entry
            }
        }
        return result
    }
    /** pinShortcuts replaces the whole package list. Keep the other IDs on this profile. */
    fun changePin(key: ShortcutKey, user: UserHandle, add: Boolean): Boolean {
        if (!launcherApps.hasShortcutHostPermission() || user !in launcherApps.profiles ||
            profileSerial(user) != key.serial) return false
        val ids = pinned(user, key.packageName)?.map { it.id }?.toMutableSet() ?: return false
        val changed = if (add) ids.add(key.id) else ids.remove(key.id)
        if (!changed) return true
        launcherApps.pinShortcuts(key.packageName, ids.toList(), user)
        return pinned(user, key.packageName)?.any { it.id == key.id } == add
    }
}
