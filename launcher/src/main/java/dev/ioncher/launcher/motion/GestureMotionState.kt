package dev.ioncher.launcher.motion

import dev.ioncher.bridge.MotionSnapshot
import dev.ioncher.bridge.NativeMotion

/** Carries the actual window pose into drag/settle; all settlement integration runs in C++. */
class GestureMotionState(snapshot: DoubleArray) {
    val initial = snapshot.clone().also(MotionSnapshot::validate)
    private val closing = DoubleArray(21)
    private val output = DoubleArray(21)
    fun beginClose(bounds: MotionRect, alpha: Float, depth: Float, radius: Float,
                   velocity: DoubleArray, target: MotionRect) {
        val values = doubleArrayOf(bounds.left.toDouble(), bounds.top.toDouble(), bounds.right.toDouble(),
            bounds.bottom.toDouble(), alpha.toDouble(), depth.toDouble(), radius.toDouble())
        val end = doubleArrayOf(target.left.toDouble(), target.top.toDouble(), target.right.toDouble(),
            target.bottom.toDouble(), 0.0, 0.0, minOf(target.width, target.height) * .22)
        for (i in values.indices) {
            closing[i * 3] = values[i]
            closing[i * 3 + 1] = velocity[i].coerceIn(-100000.0, 100000.0)
            closing[i * 3 + 2] = end[i]
        }
        // Cubic Hermite width/height stay >= 1 if their initial derivatives are
        // >= -3 * (extent - 1) / duration. Preserve the centre's incoming velocity.
        for ((first, last) in arrayOf(0 to 2, 1 to 3)) {
            val minimum = -3 * (values[last] - values[first] - 1).coerceAtLeast(0.0) /
                (WindowMotionState.CLOSE_MILLIS / 1000.0)
            val difference = closing[last * 3 + 1] - closing[first * 3 + 1]
            if (difference < minimum) {
                val centre = (closing[last * 3 + 1] + closing[first * 3 + 1]) / 2
                closing[first * 3 + 1] = centre - minimum / 2
                closing[last * 3 + 1] = centre + minimum / 2
            }
        }
    }
    fun close(seconds: Double): DoubleArray {
        NativeMotion.quadraticFrame(closing, seconds, WindowMotionState.CLOSE_MILLIS / 1000.0, true, output)
        return output
    }
    fun drag(source: MotionRect, normal: MotionRect, progress: Float): MotionRect {
        val remaining = 1 - progress.coerceIn(0f, 1f)
        return MotionRect(normal.left + (initial[0].toFloat() - source.left) * remaining,
            normal.top + (initial[2].toFloat() - source.top) * remaining,
            normal.right + (initial[4].toFloat() - source.right) * remaining,
            normal.bottom + (initial[6].toFloat() - source.bottom) * remaining)
    }
}
