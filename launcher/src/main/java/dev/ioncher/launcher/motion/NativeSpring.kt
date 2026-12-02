package dev.ioncher.launcher.motion

import android.view.Choreographer
import android.animation.ValueAnimator
import java.io.Closeable

/** Main-thread owner; retarget preserves native velocity and an in-flight frame. */
class NativeSpring(private val update: (Float) -> Unit) : Closeable, Choreographer.FrameCallback {
    companion object { init { System.loadLibrary("ioncher") } }
    private var handle = create()
    private var previous = 0L
    private var scheduled = false
    private var destination = 0f
    private var frameGeneration = 0L
    private val choreographer = Choreographer.getInstance()

    fun snap(value: Float) {
        if (handle == 0L) return
        frameGeneration++
        choreographer.removeFrameCallback(this)
        scheduled = false
        previous = 0
        destination = value
        reset(handle, value.toDouble(), 0.0)
        update(value)
    }
    fun animateTo(value: Float) {
        if (handle == 0L) return
        if (!ValueAnimator.areAnimatorsEnabled()) { snap(value); return }
        destination = value
        target(handle, value.toDouble())
        if (!scheduled) {
            // Start at request time; waiting for a second vsync added a dead frame
            // to every finger-up, especially visible on a 60 Hz screen.
            previous = System.nanoTime()
            scheduled = true
            choreographer.postFrameCallback(this)
        }
    }
    fun flingTo(value: Float, velocity: Float) {
        if (handle == 0L) return
        reset(handle, step(handle, 0.0), velocity.toDouble())
        animateTo(value)
    }
    override fun doFrame(frameTimeNanos: Long) {
        if (handle == 0L) return
        val generation = frameGeneration
        val dt = if (previous == 0L) 0.0 else ((frameTimeNanos - previous) / 1e9).coerceAtLeast(0.0)
        previous = frameTimeNanos
        update(step(handle, dt).toFloat())
        // Updates can close, snap or retarget this spring. Do not touch a freed handle or
        // enqueue a second frame when a callback has already changed the animation.
        if (handle == 0L || generation != frameGeneration) return
        if (settled(handle)) {
            scheduled = false
            previous = 0
            update(destination)
        } else choreographer.postFrameCallback(this)
    }
    override fun close() {
        frameGeneration++
        choreographer.removeFrameCallback(this)
        scheduled = false
        if (handle != 0L) destroy(handle)
        handle = 0
    }
    private external fun create(): Long
    private external fun reset(handle: Long, value: Double, velocity: Double)
    private external fun target(handle: Long, value: Double)
    private external fun step(handle: Long, dt: Double): Double
    private external fun settled(handle: Long): Boolean
    private external fun destroy(handle: Long)
}
