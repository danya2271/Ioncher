package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.SurfaceControl
import dev.ioncher.bridge.ITransitionFinish

/** Only the received parcel copy is released. WMShell owns the original leash. */
class HomeSurfaceAnimator {
    companion object {
        @Volatile var foreground = false
        @Volatile var target: ((String) -> Rect?)? = null
    }
    private val main = Handler(Looper.getMainLooper())
    private var current: Animation? = null
    private inner class Animation(
        val id: Long, val leash: SurfaceControl, val source: Rect,
        val destination: Rect, val finish: ITransitionFinish,
    ) {
        val transaction = SurfaceControl.Transaction()
        lateinit var spring: NativeSpring
        var done = false
        val watchdog = Runnable { end(true) }
        fun frame(value: Float) {
            if (done) return
            if (!foreground) { end(true); return }
            val p = value.coerceIn(0f, 1f)
            val frame = SurfaceGeometry.between(source.motionRect(), destination.motionRect(), p, arc = true)
            val pose = SurfaceGeometry.fit(source.width().toFloat(), source.height().toFloat(), frame)
            try {
                if (!leash.isValid) { end(true); return }
                transaction.setScale(leash, pose.scale, pose.scale)
                    .setPosition(leash, pose.x, pose.y)
                    .setCrop(leash, pose.cropRect())
                    .setAlpha(leash, 1f - ((p - .85f) / .15f).coerceIn(0f, 1f)).apply()
                if (value == 1f) main.post { end(true) }
            } catch (_: RuntimeException) { end(true) }
        }
        fun end(notify: Boolean) {
            if (done) return
            done = true
            main.removeCallbacks(watchdog)
            spring.close()
            transaction.close()
            leash.release()
            if (current === this) current = null
            if (notify) runCatching { finish.finish(id) }
        }
    }
    fun start(id: Long, leash: SurfaceControl, source: Rect, packageName: String,
              completion: ITransitionFinish) {
        main.post {
            val destination = if (foreground) target?.invoke(packageName) else null
            if (destination == null || source.isEmpty || !leash.isValid) {
                leash.release()
                runCatching { completion.finish(id) }
                return@post
            }
            current?.end(true)
            val animation = Animation(id, leash, Rect(source), Rect(destination), completion)
            animation.spring = NativeSpring(animation::frame)
            current = animation
            animation.spring.animateTo(1f)
            main.postDelayed(animation.watchdog, 650)
        }
    }
    fun cancel(id: Long) { main.post { current?.takeIf { it.id == id }?.end(false) } }
    fun close() { main.post { current?.end(true) } }
}
