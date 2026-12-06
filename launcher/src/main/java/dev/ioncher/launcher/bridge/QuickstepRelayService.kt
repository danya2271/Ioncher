package dev.ioncher.launcher.bridge

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import android.os.Binder
import android.os.IBinder
import dev.ioncher.bridge.IQuickstepInput
import dev.ioncher.bridge.IQuickstepRelay
import dev.ioncher.bridge.IQuickstepControl
import dev.ioncher.bridge.Protocol

/** Separate input-only endpoint; MONITOR_INPUT does not grant access to surface capabilities. */
class QuickstepRelayService : Service() {
    private fun authenticate() {
        val uid = Binder.getCallingUid()
        val packages = packageManager.getPackagesForUid(uid)?.toSet().orEmpty()
        val resource = resources.getIdentifier("config_recentsComponentName", "string", "android")
        val recents = if (resource == 0) null else ComponentName.unflattenFromString(getString(resource))
        val installed = packageManager.getApplicationInfo(Protocol.QUICKSTEP_PACKAGE, 0)
        if (Protocol.QUICKSTEP_PACKAGE !in packages || installed.uid != uid ||
            recents?.packageName != Protocol.QUICKSTEP_PACKAGE ||
            (installed.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
            packageManager.checkPermission("android.permission.MONITOR_INPUT", Protocol.QUICKSTEP_PACKAGE) !=
                PackageManager.PERMISSION_GRANTED)
            throw SecurityException("Configured privileged system Quickstep required")
    }
    private val binder = object : IQuickstepRelay.Stub() {
        override fun getProtocolVersion(): Int { authenticate(); return Protocol.VERSION }
        override fun getInputSession(): IQuickstepInput? {
            authenticate()
            if (android.os.SystemClock.uptimeMillis() - BridgeState.standaloneLastSeenUptime in 0..1500)
                return null
            val input = BridgeState.input?.takeIf { it.asBinder().isBinderAlive } ?: return null
            BridgeState.quickstepLastSeenUptime = android.os.SystemClock.uptimeMillis()
            return input
        }
        override fun attachControl(control: IQuickstepControl?) {
            authenticate()
            requireNotNull(control)
            BridgeState.quickstepControl = control
        }
    }
    override fun onBind(intent: Intent): IBinder = binder
}
