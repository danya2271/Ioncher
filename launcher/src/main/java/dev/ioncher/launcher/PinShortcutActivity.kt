package dev.ioncher.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast
import dev.ioncher.launcher.model.AppRepository
import dev.ioncher.launcher.model.WorkspaceStore

/** Only Android's confirmation request can add a tile; cancellation never accepts it. */
class PinShortcutActivity : Activity() {
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action != LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT) return finish()
        val repository = AppRepository(this)
        val apps = repository.launcherApps
        val request = runCatching { apps.getPinItemRequest(intent) }.getOrNull() ?: return finish()
        val entry = runCatching {
            if (request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT ||
                !apps.hasShortcutHostPermission() || !request.isValid) return finish()
            request.shortcutInfo?.let(repository::shortcutEntry)
        }.getOrNull()?.takeIf { it.enabled } ?: return finish()
        dialog = AlertDialog.Builder(this)
            .setIcon(entry.icon)
            .setTitle(entry.label)
            .setMessage(entry.identity.packageName)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .setPositiveButton("Добавить на рабочий стол") { _, _ ->
                val added = runCatching {
                    val store = WorkspaceStore(this)
                    store.canPlaceShortcut(entry.identity) && apps.hasShortcutHostPermission() &&
                        request.isValid && request.accept() && store.placeShortcut(entry.identity)
                }.getOrDefault(false)
                if (added) setResult(RESULT_OK)
                Toast.makeText(this, if (added) "Ярлык добавлен" else "Не удалось добавить ярлык",
                    Toast.LENGTH_SHORT).show()
                finish()
            }.show().also { it.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true }
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }
}
