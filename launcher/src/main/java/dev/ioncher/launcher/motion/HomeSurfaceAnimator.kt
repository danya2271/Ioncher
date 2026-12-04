package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.HandlerThread
import android.view.SurfaceControl
import dev.ioncher.bridge.IFrameCommit
import dev.ioncher.bridge.ITransitionFinish

/** Worker frame clock; SystemUI atomically applies window and backdrop geometry. */
class HomeSurfaceAnimator(private val authenticate: () -> Unit) {
    companion object {
        @Volatile var foreground = false
        @Volatile var target: ((String) -> Rect?)? = null
        var environment: ((Float) -> Unit)? = null
        @Volatile var active = false
    }
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("IoncherWindowMotion").apply { start() }
    private val animation = Handler(thread.looper)
    @Volatile private var current: Animation? = null
    private inner class Animation(
        val id: Long, val leash: SurfaceControl, val source: Rect,
        val destination: Rect, val opening: Boolean, val finish: ITransitionFinish,
    ) {
        lateinit var motion: FrameMotion
        @Volatile var done = false
        var endpoint: FrameCompletion? = null
        val watchdog = Runnable { endpoint?.timeout() ?: frame(1f) }
        val commitTimeout = Runnable { endpoint?.timeout() }
        fun frame(value: Float) {
            if (done || endpoint != null) return
            val p = value.coerceIn(0f, 1f)
            val from = if (opening) destination else source
            val to = if (opening) source else destination
            val frame = SurfaceGeometry.between(from.motionRect(), to.motionRect(), p)
            val depth = if (opening) p else 1f - p
            val gate = if (value == 1f) FrameCompletion { timedOut ->
                android.util.Log.i("IoncherBridge", "Window endpoint committed: id=$id, fallback=$timedOut")
                end(true)
            }.also { endpoint = it; animation.postDelayed(commitTimeout, 160) } else null
            try {
                if (!leash.isValid) { end(true); return }
                val alpha = if (opening) MotionTiming.reveal(p, 0f, .12f) else
                    1f - MotionTiming.reveal(p, .65f, .97f)
                val ack = gate?.let {
                    object : IFrameCommit.Stub() {
                        override fun committed(sessionId: Long) {
                            authenticate()
                            if (sessionId == id) animation.post {
                                if (!done) {
                                    android.util.Log.i("IoncherBridge", "Window surface committed: id=$id")
                                    it.surfaceCommitted()
                                }
                            }
                        }
                    }
                }
                finish.frame(id, RectF(frame.left, frame.top, frame.right, frame.bottom), alpha, depth,
                    minOf(frame.width, frame.height) * .22f * (if (opening) 1f - p else p), ack)
                // SystemUI owns the HOME transform and the returning icon as well.
            } catch (_: RuntimeException) { end(true) }
            catch (_: android.os.RemoteException) { end(true) }
        }
        fun end(notify: Boolean) {
            if (done) return
            done = true
            endpoint?.cancel()
            animation.removeCallbacks(watchdog)
            animation.removeCallbacks(commitTimeout)
            motion.close()
            leash.release()
            if (current === this) current = null
            // Do not let old queued cleanup erase a newer transition's terminal artwork.
            main.post {
                if (current == null) {
                    environment?.invoke(0f)
                    active = false
                }
            }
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
        active = true
        animation.post {
            android.util.Log.i("IoncherBridge", "Window animation starting: id=$id, opening=$opening")
            if (source.isEmpty || launchIcon.isEmpty || !leash.isValid) {
                leash.release()
                runCatching { completion.finish(id) }
                if (current == null) active = false
                return@post
            }
            current?.end(true)
            val next = Animation(id, leash, Rect(source), Rect(launchIcon), opening, completion)
            next.motion = FrameMotion(next::frame)
            current = next
            animation.postDelayed(next.watchdog, 750)
            next.motion.start(420, MotionTiming::window)
        }
    }
    fun cancel(id: Long) { animation.post { current?.takeIf { it.id == id }?.end(false) } }
    fun close() { animation.post { current?.end(true) } }
    fun destroy() { animation.post { current?.end(true); thread.quitSafely() } }
}
