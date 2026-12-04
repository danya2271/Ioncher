package dev.ioncher.launcher.motion

import android.animation.ValueAnimator
import android.os.Looper
import android.view.Choreographer
import java.io.Closeable

/** Finite, interruptible settlement with a monotonic clock and an explicit terminal frame. */
class FrameMotion(private val update: (Float) -> Unit) : Choreographer.FrameCallback, Closeable {
    private val owner = Looper.myLooper()
    private val choreographer = Choreographer.getInstance()
    private var start = 0L
    private var duration = 1L
    private var generation = 0
    private var running = false
    private var curve: (Float) -> Float = MotionTiming::emphasized

    fun start(milliseconds: Long, easing: (Float) -> Float = MotionTiming::emphasized) {
        check(Looper.myLooper() == owner)
        close()
        val token = generation
        curve = easing
        duration = milliseconds.coerceAtLeast(1) * 1_000_000
        start = System.nanoTime()
        running = true
        update(0f)
        if (!running || token != generation) return
        if (!ValueAnimator.areAnimatorsEnabled()) {
            running = false
            update(1f)
        } else choreographer.postFrameCallback(this)
    }
    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val token = generation
        val time = ((frameTimeNanos - start).toDouble() / duration).toFloat().coerceIn(0f, 1f)
        if (time == 1f) running = false
        update(if (time == 1f) 1f else curve(time))
        if (running && token == generation) choreographer.postFrameCallback(this)
    }
    override fun close() {
        generation++
        running = false
        choreographer.removeFrameCallback(this)
    }
}
