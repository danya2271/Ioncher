package dev.ioncher.launcher.bridge

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import dev.ioncher.bridge.IIoncherBridge
import dev.ioncher.bridge.ISystemUiSession
import dev.ioncher.bridge.ILauncherAnimation
import dev.ioncher.bridge.ITransitionFinish
import dev.ioncher.bridge.Protocol
import dev.ioncher.launcher.motion.AnimationPreferences
import dev.ioncher.launcher.motion.HomeIconVisibility
import dev.ioncher.launcher.motion.HomeSurfaceAnimator
import dev.ioncher.launcher.motion.RecentsAnimation
import dev.ioncher.bridge.IRecentsSession
import dev.ioncher.bridge.IQuickstepInput
import dev.ioncher.bridge.IQuickstepControl
import android.os.Bundle
import dev.ioncher.bridge.IHistorySession
import dev.ioncher.launcher.motion.HistoryAnimation

object BridgeState {
    @Volatile var input: IQuickstepInput? = null
    @Volatile var quickstepLastSeenUptime = 0L
    @Volatile var quickstepControl: IQuickstepControl? = null
    @Volatile var standaloneLastSeenUptime = 0L
    @Volatile var systemUi: ISystemUiSession? = null
    @Volatile var status = "SystemUI не подключён"
    @Volatile var transitions = 0L

    fun quickstepConnected(now: Long = android.os.SystemClock.uptimeMillis()): Boolean =
        input?.asBinder()?.isBinderAlive == true &&
            (now - quickstepLastSeenUptime in 0..1500 || now - standaloneLastSeenUptime in 0..1500)
}

/** STATUS_BAR_SERVICE restricts binding; verify platform-signed SystemUI on every call. */
class SystemUiBridgeService : Service() {
    private val lock = Any()
    @Volatile private var systemUiUid = -1
    private var session: ISystemUiSession? = null
    private var death: IBinder.DeathRecipient? = null
    private var lastSequence = 0L
    private val animator = HomeSurfaceAnimator(::authenticate)
    private val recents = RecentsAnimation(::authenticate)
    private val history = HistoryAnimation(::authenticate)
    private val animationBinder = object : ILauncherAnimation.Stub() {
        override fun homeIconState(id: Long, recents: Boolean, packages: Array<String>?, ready: dev.ioncher.bridge.IHomeIconsReady?) {
            authenticate()
            require(id > 0 && packages != null && packages.size <= 32)
            require(packages.all { dev.ioncher.bridge.ShortcutIcon.valid(it) || it.length in 1..256 && it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) })
            HomeIconVisibility.state(id, recents, packages, ready)
        }
        override fun historyStarted(id: Long, replacingRecentsId: Long, tasks: Array<Bundle>?, commands: IHistorySession?) {
            authenticate()
            require(id > 0 && replacingRecentsId >= 0 && tasks != null && tasks.size <= 32 && commands != null)
            require((clientCapabilities() and Protocol.CAP_RECENTS_CLIENT) != 0)
            require(tasks.map { it.getInt("taskId", -1) }.toSet().size == tasks.size)
            require(tasks.all {
                val bounds = it.getParcelable("bounds", android.graphics.Rect::class.java)
                it.getInt("taskId", -1) >= 0 && it.getString("package")?.length in 1..256 &&
                    (it.getString("title")?.length ?: 0) <= 160 && bounds != null &&
                    bounds.width() in 1..16384 && bounds.height() in 1..16384 &&
                    it.keySet().all { key -> key in setOf("taskId", "package", "title", "bounds") }
            })
            if (replacingRecentsId == 0L) history.start(id, tasks, commands)
            else recents.continueAsHistory(replacingRecentsId, { history.show(id, tasks, commands, true) },
                {
                    recents.ended(replacingRecentsId)
                    runCatching { commands.finish(id) }
                })
        }
        override fun historyProgress(id: Long, progress: Float, destination: Int) {
            authenticate()
            require(id > 0 && progress.isFinite() && progress in 0f..1f && destination in 0..3)
            history.progress(id, progress, destination)
        }
        override fun historyTaskRemoved(id: Long, task: Int) {
            authenticate(); require(id > 0 && task >= 0); history.removed(id, task)
        }
        override fun historyEnded(id: Long) { authenticate(); require(id > 0); history.ended(id) }
        override fun homeTap(id: Long, component: String, x: Float, y: Float, time: Long) {
            authenticate()
            dev.ioncher.bridge.GestureInput.validate(x, y, time, android.os.SystemClock.uptimeMillis())
            require(id > 0 && (dev.ioncher.bridge.ShortcutIcon.valid(component) ||
                android.content.ComponentName.unflattenFromString(Protocol.bounded(component, 512)) != null))
            recents.homeTap(id, component, x, y, time)
        }
        override fun overviewInput(id: Long, action: Int, x: Float, y: Float, down: Long, time: Long) {
            authenticate()
            dev.ioncher.bridge.GestureInput.validate(x, y, time, android.os.SystemClock.uptimeMillis())
            require(action in 0..3 && down > 0 && down <= time && time - down <= 15000)
            recents.overviewInput(id, action, x, y, down, time)
        }
        override fun animateWindow(id: Long, surface: android.view.SurfaceControl?,
                                   source: android.graphics.Rect?, icon: android.graphics.Rect?,
                                   packageName: String?, taskId: Int, opening: Boolean, completion: ITransitionFinish?,
                                   initialMotion: DoubleArray?) {
            authenticate()
            require(id > 0)
            require(taskId >= 0)
            requireNotNull(surface)
            android.util.Log.i("IoncherBridge", "Window animation received: id=$id, opening=$opening")
            try {
                requireNotNull(source)
                requireNotNull(completion)
                initialMotion?.let(dev.ioncher.bridge.MotionSnapshot::validate)
                val app = Protocol.bounded(packageName, 256)
                require(source.width() in 1..16384 && source.height() in 1..16384)
                require(source.left in -16384..16384 && source.top in -16384..16384)
                require(icon == null || (!icon.isEmpty && icon.left >= 0 && icon.top >= 0 &&
                    icon.right <= 16384 && icon.bottom <= 16384 &&
                    icon.width() <= 2048 && icon.height() <= 2048))
                if ((clientCapabilities() and Protocol.CAP_OWN_TRANSITION) == 0) {
                    surface.release()
                    completion.finish(id)
                    return
                }
                animator.start(id, surface, source, icon, app, opening, completion, taskId, initialMotion)
            } catch (error: RuntimeException) {
                surface.release()
                throw error
            }
        }
        override fun cancel(id: Long) { authenticate(); animator.cancel(id) }
        override fun windowMotionState(id: Long, active: Boolean) {
            authenticate(); require(id > 0); animator.shellState(id, active)
        }
        override fun retargetWindow(id: Long, opening: Boolean) {
            authenticate(); require(id > 0); animator.retarget(id, opening)
        }
        override fun recentsStarted(id: Long, tasks: Array<Bundle>?, commands: IRecentsSession?) {
            authenticate()
            try {
                require(id > 0 && commands != null && tasks != null && tasks.size in 1..32)
                require((clientCapabilities() and Protocol.CAP_INTERACTIVE_RECENTS) != 0)
                require(tasks.map { it.getInt("taskId", -1) }.toSet().size == tasks.size)
                require(tasks.all {
                    it.getDoubleArray("motion")?.let(dev.ioncher.bridge.MotionSnapshot::validate)
                    val bounds = it.getParcelable("bounds", android.graphics.Rect::class.java)
                    it.getInt("taskId", -1) >= 0 && bounds != null &&
                        bounds.width() in 1..16384 && bounds.height() in 1..16384 &&
                        (it.getParcelable("icon", android.graphics.Rect::class.java)?.let { icon ->
                            !icon.isEmpty && icon.left in 0..16384 && icon.top in 0..16384 &&
                                icon.right in 1..16384 && icon.bottom in 1..16384 &&
                                icon.width() <= 2048 && icon.height() <= 2048
                        } ?: true) &&
                        it.getString("package")?.length in 1..256 &&
                        it.getParcelable("leash", android.view.SurfaceControl::class.java)?.isValid == true
                })
                history.close()
                recents.start(id, tasks, commands)
            } catch (error: RuntimeException) {
                tasks?.forEach {
                    it.getParcelable("leash", android.view.SurfaceControl::class.java)?.release()
                }
                runCatching { commands?.finish(id, false) }
                throw error
            }
        }
        override fun gestureProgress(id: Long, progress: Float, destination: Int, velocity: Float, horizontal: Float) {
            authenticate()
            require(progress.isFinite() && progress in 0f..1f && destination in 0..3)
            require(velocity.isFinite() && velocity in -8f..8f && horizontal.isFinite() && horizontal in -1f..1f)
            recents.progress(id, progress, destination, velocity, horizontal)
        }
        override fun recentsTakeover(id: Long, poses: Array<Bundle>?, progress: Float,
                                     destination: Int, velocity: Float, horizontal: Float) {
            authenticate()
            require(id > 0 && poses != null && poses.size in 1..32)
            require(poses.map { it.getInt("taskId", -1) }.toSet().size == poses.size)
            require(poses.all { it.getInt("taskId", -1) >= 0 && it.getDoubleArray("motion")?.let { motion ->
                dev.ioncher.bridge.MotionSnapshot.validate(motion); true } == true })
            require(progress.isFinite() && progress in 0f..1f && destination in 2..3)
            require(velocity.isFinite() && velocity in -8f..8f && horizontal.isFinite() && horizontal in -1f..1f)
            recents.takeover(id, poses, progress, destination, velocity, horizontal)
        }
        override fun recentsEnded(id: Long, cancelled: Boolean) { authenticate(); recents.ended(id) }
        override fun recentsCatalogue(id: Long, tasks: Array<Bundle>?, commands: IHistorySession?) {
            authenticate()
            require(id > 0 && tasks != null && commands != null && tasks.size in 1..32)
            require((clientCapabilities() and Protocol.CAP_RECENTS_CLIENT) != 0)
            require(tasks.map { it.getInt("taskId", -1) }.toSet().size == tasks.size)
            require(tasks.all {
                val bounds = it.getParcelable("bounds", android.graphics.Rect::class.java)
                it.getInt("taskId", -1) >= 0 && it.getString("package")?.length in 1..256 &&
                    (it.getString("title")?.length ?: 0) <= 160 && bounds != null &&
                    bounds.width() in 1..16384 && bounds.height() in 1..16384 &&
                    bounds.left in -16384..16384 && bounds.top in -16384..16384 &&
                    bounds.right in -16384..16384 && bounds.bottom in -16384..16384 &&
                    it.keySet().all { key -> key in setOf("taskId", "package", "title", "bounds", "live") }
            })
            recents.catalogue(id, tasks, commands)
        }
        override fun recentsTaskRemoved(id: Long, task: Int) {
            authenticate(); require(id > 0 && task >= 0); recents.removed(id, task)
        }
        override fun recentsDepth(id: Long, depth: Float, joinedWindows: Boolean) {
            authenticate(); require(id > 0 && depth.isFinite() && depth in 0f..1f)
            recents.depth(id, depth, joinedWindows)
        }
    }
    private fun clientCapabilities(): Int {
        val enabled = getSharedPreferences("workspace", MODE_PRIVATE)
            .getBoolean("interactive_recents_v5", true)
        return Protocol.CAP_OBSERVE or
            (if (enabled && RecentsAnimation.host != null) Protocol.CAP_RECENTS_CLIENT else 0) or
            (if (enabled && getSharedPreferences("workspace", MODE_PRIVATE)
                .getBoolean("standalone_quickstep_v1", false)) Protocol.CAP_STANDALONE_REQUEST else 0) or
            (if (HomeSurfaceAnimator.target != null) Protocol.CAP_OWN_TRANSITION else 0) or
            (if (enabled && RecentsAnimation.host != null && BridgeState.quickstepConnected())
                Protocol.CAP_INTERACTIVE_RECENTS else 0)
    }

    private fun authenticate() {
        val uid = Binder.getCallingUid()
        var expected = systemUiUid
        if (expected < 0) {
            if (packageManager.checkSignatures("android", Protocol.SYSTEM_UI_PACKAGE) != PackageManager.SIGNATURE_MATCH)
                throw SecurityException("Platform-signed SystemUI required")
            expected = packageManager.getPackageUid(Protocol.SYSTEM_UI_PACKAGE, 0)
            systemUiUid = expected
        }
        if (uid != expected)
            throw SecurityException("Platform-signed SystemUI required")
    }
    private fun clearSession() {
        HomeIconVisibility.clear()
        BridgeState.input = null
        BridgeState.systemUi = null
        BridgeState.standaloneLastSeenUptime = 0L
        BridgeState.quickstepLastSeenUptime = 0L
        val previous = session
        val recipient = death
        session = null
        death = null
        lastSequence = 0
        if (previous != null && recipient != null)
            previous.asBinder().unlinkToDeath(recipient, 0)
    }
    private val binder = object : IIoncherBridge.Stub() {
        override fun getProtocolVersion(): Int { authenticate(); return Protocol.VERSION }
        override fun getAnimationSettings(): LongArray { authenticate(); return AnimationPreferences.wire() }
        override fun getClientCapabilities(): Int { authenticate(); return clientCapabilities() }
        override fun getAnimationClient(): ILauncherAnimation { authenticate(); return animationBinder }
        override fun getQuickstepControl(): IQuickstepControl? {
            authenticate()
            return BridgeState.quickstepControl?.takeIf { it.asBinder().isBinderAlive }
        }
        override fun setInputProviderState(active: Boolean, uptime: Long) {
            authenticate()
            val now = android.os.SystemClock.uptimeMillis()
            require(uptime > 0 && now - uptime in 0..1500)
            synchronized(lock) {
                check(session != null) { "SystemUI session missing" }
                BridgeState.standaloneLastSeenUptime = if (active) now else 0L
            }
        }
        override fun attachInput(input: IQuickstepInput?) {
            authenticate()
            requireNotNull(input)
            synchronized(lock) {
                check(session != null) { "Attach the SystemUI session first" }
                BridgeState.input = input
            }
        }
        override fun attach(client: ISystemUiSession?, version: Int, capabilities: Int,
                            adapter: String?, fingerprint: String?) {
            authenticate()
            requireNotNull(client)
            require(Protocol.compatible(version, capabilities)) { "Unsupported protocol/capability" }
            val name = Protocol.bounded(adapter, 160)
            Protocol.bounded(fingerprint, 512)
            synchronized(lock) {
                clearSession()
                val endpoint = client.asBinder()
                val recipient = IBinder.DeathRecipient {
                    synchronized(lock) {
                        if (session?.asBinder() == endpoint) {
                            clearSession()
                            animator.close()
                            recents.close()
                            history.close()
                            BridgeState.status = "Соединение с SystemUI потеряно"
                        }
                    }
                }
                endpoint.linkToDeath(recipient, 0)
                session = client
                BridgeState.systemUi = client
                death = recipient
                BridgeState.transitions = 0
                BridgeState.status = "Мост подключён: $name"
            }
        }
        override fun transitionObserved(sequence: Long, type: Int, changeCount: Int) {
            authenticate()
            Protocol.validateNotice(sequence, changeCount)
            synchronized(lock) {
                if (session == null || sequence <= lastSequence) return
                lastSequence = sequence
                BridgeState.transitions++
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        AnimationPreferences.initialize(this)
    }
    override fun onBind(intent: Intent): IBinder = binder
    override fun onDestroy() {
        synchronized(lock) { clearSession() }
        animator.destroy()
        recents.destroy()
        history.close()
        BridgeState.status = "Сервис моста остановлен"
        super.onDestroy()
    }
}
