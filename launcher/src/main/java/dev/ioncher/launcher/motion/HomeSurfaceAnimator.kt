package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.HandlerThread
import android.view.SurfaceControl
import android.view.Choreographer
import android.animation.ValueAnimator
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
    private val running = linkedMapOf<Long, Animation>()
    private val shellRunning = mutableSetOf<Long>()
    fun shellState(id: Long, started: Boolean) {
        animation.post {
            if (started) {
                if (shellRunning.size < 8) shellRunning.add(id)
            } else shellRunning.remove(id)
            active = running.isNotEmpty() || shellRunning.isNotEmpty()
        }
    }
    private inner class Animation(
        val id: Long, val leash: SurfaceControl, val source: Rect,
        val destination: Rect, val opening: Boolean, val finish: ITransitionFinish, val app: String, val taskId: Int,
        previous: WindowMotionState?, initialMotion: DoubleArray?,
    ) : Choreographer.FrameCallback {
        var state = WindowMotionState(source.motionRect(), destination.motionRect(), opening, previous, initialMotion)
        private val choreographer = Choreographer.getInstance()
        private var time = System.nanoTime()
        @Volatile var done = false
        var endpoint: FrameCompletion? = null
        val watchdog = Runnable { endpoint?.timeout() ?: frame(1f) }
        val commitTimeout = Runnable { endpoint?.timeout() }
        fun start() {
            frame(0f)
            if (!done && endpoint == null) {
                if (ValueAnimator.areAnimatorsEnabled()) choreographer.postFrameCallback(this)
                else frame(1f)
            }
        }
        fun retarget(opening: Boolean) {
            if (done) return
            endpoint?.cancel(); endpoint = null
            animation.removeCallbacks(commitTimeout)
            state = WindowMotionState(source.motionRect(), destination.motionRect(), opening, state)
            time = System.nanoTime()
            animation.removeCallbacks(watchdog)
            animation.postDelayed(watchdog, 750)
            choreographer.removeFrameCallback(this)
            choreographer.postFrameCallback(this)
        }
        override fun doFrame(frameTimeNanos: Long) {
            if (done || endpoint != null) return
            state.step(((frameTimeNanos - time) / 1e9).coerceAtLeast(0.0))
            time = frameTimeNanos
            frame(if (state.settled()) 1f else 0f)
            if (!done && endpoint == null) choreographer.postFrameCallback(this)
        }
        fun frame(value: Float) {
            if (done || endpoint != null) return
            try {
                if (value == 1f) state.terminal()
                val frame = state.bounds
                val alpha = state.alpha
                val depth = state.depth
                val gate = if (value == 1f) FrameCompletion { timedOut ->
                    android.util.Log.i("IoncherBridge", "Window endpoint committed: id=$id, fallback=$timedOut")
                    end(true)
                }.also { endpoint = it; animation.postDelayed(commitTimeout, 160) } else null
                if (!leash.isValid) { end(true); return }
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
                    state.radius, ack)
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
            choreographer.removeFrameCallback(this)
            leash.release()
            running.remove(id, this)
            // Do not let old queued cleanup erase a newer transition's terminal artwork.
            active = running.isNotEmpty() || shellRunning.isNotEmpty()
            main.post {
                if (!active) {
                    environment?.invoke(0f)
                    active = false
                }
            }
            if (notify) runCatching { finish.finish(id) }
            android.util.Log.i("IoncherBridge", "Window animation ended: id=$id, notify=$notify")
        }
    }
    @JvmOverloads
    fun start(id: Long, leash: SurfaceControl, source: Rect, launchIcon: Rect?, packageName: String,
              opening: Boolean, completion: ITransitionFinish, taskId: Int = -1, initialMotion: DoubleArray? = null) {
        if (launchIcon == null) {
            main.post {
                val icon = target?.invoke(packageName)
                if (icon == null) {
                    leash.release()
                    runCatching { completion.finish(id) }
                } else start(id, leash, source, icon, packageName, opening, completion, taskId, initialMotion)
            }
            return
        }
        active = true
        animation.post {
            android.util.Log.i("IoncherBridge", "Window animation starting: id=$id, opening=$opening")
            if (source.isEmpty || launchIcon.isEmpty || !leash.isValid) {
                leash.release()
                runCatching { completion.finish(id) }
                active = running.isNotEmpty() || shellRunning.isNotEmpty()
                return@post
            }
            if (running.size >= 8 || running.containsKey(id)) {
                leash.release(); runCatching { completion.finish(id) }; return@post
            }
            val prior = running.values.lastOrNull {
                it.app == packageName && it.taskId == taskId && !it.done
            }
            val next = Animation(id, leash, Rect(source), Rect(launchIcon), opening, completion,
                packageName, taskId, prior?.state, initialMotion)
            if (prior == null && initialMotion == null) running.values.lastOrNull()?.let { next.state.inheritDepth(it.state) }
            // Same task transfers its pose; unrelated app animations continue concurrently.
            running[id] = next
            active = true
            prior?.end(true)
            animation.postDelayed(next.watchdog, 750)
            next.start()
        }
    }
    fun cancel(id: Long) { animation.post { running[id]?.end(false) } }
    fun retarget(id: Long, opening: Boolean) { animation.post { running[id]?.retarget(opening) } }
    fun close() { animation.post { shellRunning.clear(); running.values.toList().forEach { it.end(true) }; active = false } }
    fun destroy() { animation.post { shellRunning.clear(); running.values.toList().forEach { it.end(true) }; active = false; thread.quitSafely() } }
}
