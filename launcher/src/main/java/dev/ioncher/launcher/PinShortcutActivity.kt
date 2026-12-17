package dev.ioncher.launcher

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.UUID

/** Relay only the protected system request, never a caller-provided shortcut Intent. */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (savedInstanceState != null || intent.action != LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT) return
            val apps = getSystemService(LauncherApps::class.java)
            val request = apps.getPinItemRequest(intent) ?: return
            if (request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT ||
                !apps.hasShortcutHostPermission() || !request.isValid) return
            // Present the sheet in HOME's ViewRoot so a single finger can drag straight
            // onto the real grid. No global ClipData and no exported request capability.
            val token = UUID.randomUUID().toString()
            pending = token to request
            Handler(Looper.getMainLooper()).postDelayed({ if (pending?.first == token) pending = null }, 5000)
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClass(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA, token))
        } catch (_: RuntimeException) {
            // Malformed, expired or unresolvable request: never accept it.
        } finally { finish() }
    }

    companion object {
        private const val EXTRA = "dev.ioncher.pin.TOKEN"
        private var pending: Pair<String, LauncherApps.PinItemRequest>? = null // Main thread only.
        internal fun take(intent: Intent): LauncherApps.PinItemRequest? {
            val current = pending ?: return null
            if (intent.getStringExtra(EXTRA) != current.first) return null
            pending = null
            return current.second
        }
    }
}
