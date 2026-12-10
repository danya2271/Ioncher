package dev.ioncher.launcher.motion

import dev.ioncher.bridge.NativeMotion

/** Time curves are only used after release. Finger tracking is never time-interpolated. */
object MotionTiming {
    fun emphasized(time: Float): Float = bezier(time, .18f, .78f, .22f, 1f)
    /** Window motion starts from rest; do not jump to high speed on the first frame. */
    fun window(time: Float): Float = bezier(time, .22f, 0f, .12f, 1f)
    fun closeWindow(time: Float): Float = NativeMotion.quadratic(time)

    fun bezier(time: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        return NativeMotion.bezier(time, x1, y1, x2, y2)
    }

    /** Cubic Hermite settlement: preserve release speed, stop at the destination, no overshoot. */
    fun settle(time: Float, initialSpeed: Float): Float {
        return NativeMotion.settle(time, initialSpeed)
    }

    fun reveal(value: Float, start: Float, end: Float): Float {
        return NativeMotion.reveal(value, start, end)
    }
}
