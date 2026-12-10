package dev.ioncher.launcher.motion

import dev.ioncher.bridge.MotionSnapshot
import dev.ioncher.bridge.CloseMotion

/** Carries the actual window pose into drag/settle; all settlement integration runs in C++. */
class GestureMotionState(snapshot: DoubleArray) {
    val initial = snapshot.clone().also(MotionSnapshot::validate)
    private var closing: CloseMotion? = null
    val durationMillis get() = closing?.durationMillis() ?: WindowMotionState.CLOSE_MILLIS
    fun beginClose(bounds: MotionRect, alpha: Float, depth: Float, radius: Float,
                   velocity: DoubleArray, target: MotionRect) {
        val values = doubleArrayOf(bounds.left.toDouble(), bounds.top.toDouble(), bounds.right.toDouble(),
            bounds.bottom.toDouble(), alpha.toDouble(), depth.toDouble(), radius.toDouble())
        val pose = DoubleArray(14) { i -> if (i % 2 == 0) values[i / 2] else velocity[i / 2] }
        closing = CloseMotion(pose, doubleArrayOf(target.left.toDouble(), target.top.toDouble(),
            target.right.toDouble(), target.bottom.toDouble(), 0.0, 0.0, minOf(target.width, target.height) * .22),
            maxOf(bounds.width, bounds.height, target.width, target.height).toDouble(), 0.0,
            false, AnimationPreferences.current)
    }
    fun close(seconds: Double): DoubleArray = requireNotNull(closing).sample(seconds)
    fun drag(source: MotionRect, normal: MotionRect, progress: Float): MotionRect {
        if (progress == 0f) return MotionRect(initial[0].toFloat(), initial[2].toFloat(), initial[4].toFloat(), initial[6].toFloat())
        val remaining = 1 - progress.coerceIn(0f, 1f)
        return MotionRect(normal.left + (initial[0].toFloat() - source.left) * remaining,
            normal.top + (initial[2].toFloat() - source.top) * remaining,
            normal.right + (initial[4].toFloat() - source.right) * remaining,
            normal.bottom + (initial[6].toFloat() - source.bottom) * remaining)
    }
}
