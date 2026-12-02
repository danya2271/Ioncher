package dev.ioncher.launcher.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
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

class AppRepository(private val context: Context) {
    val launcherApps: LauncherApps = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    // Called on an executor: labels and badged icons may involve disk/Binder work.
    fun load(): List<AppEntry> {
        val result = ArrayList<AppEntry>()
        for (user in launcherApps.profiles) {
            // Private Space needs a dedicated unlock/visibility UX, not leaked search results.
            if (Build.VERSION.SDK_INT >= 35) {
                val type = runCatching { launcherApps.getLauncherUserInfo(user)?.userType }.getOrNull()
                if (type == "android.os.usertype.profile.PRIVATE") continue
            }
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
}
