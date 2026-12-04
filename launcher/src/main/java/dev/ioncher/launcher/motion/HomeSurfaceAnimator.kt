package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.HandlerThread
import android.view.SurfaceControl
import dev.ioncher.bridge.ITransitionFinish

/** Only the received parcel copy is released. WMShell owns the original leash. */
class HomeSurfaceAnimator {
    companion object {
        @Volatile var foreground = false
        @Volatile var target: ((String) -> Rect?)? = null
        var environment: ((Float) -> Unit)? = null
        var iconFrame: ((String, Rect?, Float) -> Unit)? = null
        @Volatile var active = false
    }
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("IoncherWindowMotion").apply { start() }
    private val animation = Handler(thread.looper)
    private data class UiFrame(val depth: Float?, val app: String, val bounds: Rect?, val alpha: Float)
    private var uiFrame: UiFrame? = null
    private var uiQueued = false
    private val uiLock = Any()
    private fun publish(frame: UiFrame) {
        synchronized(uiLock) {
            uiFrame = frame
            if (uiQueued) return
            uiQueued = true
        }
        main.post {
            val latest = synchronized(uiLock) { uiQueued = false; uiFrame.also { uiFrame = null } }
            latest?.let {
                it.depth?.let { depth -> environment?.invoke(depth) }
                iconFrame?.invoke(it.app, it.bounds, it.alpha)
            }
        }
    }
    private var current: Animation? = null
    private inner class Animation(
        val id: Long, val leash: SurfaceControl, val source: Rect,
        val destination: Rect, val opening: Boolean, val finish: ITransitionFinish,
        val packageName: String,
    ) {
        val transaction = SurfaceControl.Transaction()
        lateinit var motion: FrameMotion
        var done = false
        val watchdog = Runnable { frame(1f) }
        fun frame(value: Float) {
            if (done) return
            val p = value.coerceIn(0f, 1f)
            val from = if (opening) destination else source
            val to = if (opening) source else destination
            val frame = SurfaceGeometry.between(from.motionRect(), to.motionRect(), p)
            val pose = SurfaceGeometry.fit(source.width().toFloat(), source.height().toFloat(), frame)
            try {
                if (!leash.isValid) { end(true); return }
                transaction.setScale(leash, pose.scale, pose.scale)
                    .setPosition(leash, pose.x, pose.y)
                    .setCrop(leash, pose.cropRect())
                    .setAlpha(leash, if (opening) MotionTiming.reveal(p, 0f, .12f) else
                        1f - MotionTiming.reveal(p, .72f, 1f)).apply()
                val depth = if (opening) p else 1f - p
                publish(UiFrame(depth, packageName, if (opening) null else Rect(
                    frame.left.toInt(), frame.top.toInt(), frame.right.toInt(), frame.bottom.toInt()),
                    if (opening) 0f else MotionTiming.reveal(p, .62f, .96f)))
                finish.frame(id, depth, minOf(frame.width, frame.height) * .22f *
                    (if (opening) 1f - p else p) / pose.scale)
                if (value == 1f) end(true)
            } catch (_: RuntimeException) { end(true) }
            catch (_: android.os.RemoteException) { end(true) }
        }
        fun end(notify: Boolean) {
            if (done) return
            done = true
            animation.removeCallbacks(watchdog)
            motion.close()
            transaction.close()
            leash.release()
            if (current === this) current = null
            active = false
            // UI is cosmetic; a blocked ViewRoot must not hold Shell completion hostage.
            publish(UiFrame(if (opening) null else 0f, packageName, null, 0f))
            if (notify) runCatching { finish.finish(id) }
            android.util.Log.i("IoncherBridge", "Window animation ended: id=$id, notify=$notify")
        }
    }
    fun start(id: Long, leash: SurfaceControl, source: Rect, launchIcon: Rect?, packageName: String,
              opening: Boolean, completion: ITransitionFinish) {
        if (launchIcon == null) {
            main.post {
                val icon = target?.invoke(packageName)
                if (icon == null) {
                    leash.release()
                    runCatching { completion.finish(id) }
                } else start(id, leash, source, icon, packageName, opening, completion)
            }
            return
        }
        animation.post {
            android.util.Log.i("IoncherBridge", "Window animation starting: id=$id, opening=$opening")
            if (source.isEmpty || launchIcon.isEmpty || !source.contains(launchIcon) || !leash.isValid) {
                leash.release()
                runCatching { completion.finish(id) }
                return@post
            }
            current?.end(true)
            val next = Animation(id, leash, Rect(source), Rect(launchIcon), opening, completion, packageName)
            next.motion = FrameMotion(next::frame)
            current = next
            active = true
            animation.postDelayed(next.watchdog, 650)
            next.motion.start(if (opening) 420 else 380)
        }
    }
    fun cancel(id: Long) { animation.post { current?.takeIf { it.id == id }?.end(false) } }
    fun close() { animation.post { current?.end(true) } }
    fun destroy() { animation.post { current?.end(true); thread.quitSafely() } }
}
