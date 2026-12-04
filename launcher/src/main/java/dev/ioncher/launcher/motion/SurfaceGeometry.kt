package dev.ioncher.launcher.motion

import kotlin.math.max
import kotlin.math.min

/** Screen-space geometry, deliberately independent of framework/surface handles. */
data class MotionRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

data class SurfacePose(
    val scale: Float, val x: Float, val y: Float,
    val cropLeft: Float, val cropTop: Float, val cropRight: Float, val cropBottom: Float,
)

object SurfaceGeometry {
    fun between(start: MotionRect, end: MotionRect, progress: Float, arc: Boolean = false): MotionRect {
        val p = progress.coerceIn(0f, 1f)
        fun lerp(a: Float, b: Float) = a + (b - a) * p
        val width = lerp(start.width, end.width)
        val height = lerp(start.height, end.height)
        val x = lerp((start.left + start.right) / 2, (end.left + end.right) / 2)
        // A shallow arc, with exactly the same endpoints as straight interpolation.
        val offset = if (arc) (end.top - start.top) * -.12f * 4f * p * (1f - p) else 0f
        val y = lerp((start.top + start.bottom) / 2, (end.top + end.bottom) / 2) + offset
        return MotionRect(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
    }

    /** Cover the destination by cropping, never by stretching text/artwork on one axis. */
    fun fit(sourceWidth: Float, sourceHeight: Float, frame: MotionRect): SurfacePose {
        require(sourceWidth > 0 && sourceHeight > 0 && frame.width > 0 && frame.height > 0)
        val scale = max(frame.width / sourceWidth, frame.height / sourceHeight)
        val width = min(sourceWidth, frame.width / scale)
        val height = min(sourceHeight, frame.height / scale)
        val left = (sourceWidth - width) / 2
        val top = (sourceHeight - height) / 2
        return SurfacePose(scale, frame.left - left * scale, frame.top - top * scale,
            left, top, left + width, top + height)
    }
}

/** Keeps the last presented rectangle across finger-up and retargets. */
class SurfaceTrack(private val source: MotionRect) {
    var current = source
        private set
    private var start = source

    fun drag(card: MotionRect, progress: Float): MotionRect {
        current = SurfaceGeometry.between(source, card, progress)
        return current
    }
    /** Finger travel remains responsive beyond the overview size; no hard .65 endpoint. */
    fun dragFollowing(card: MotionRect, progress: Float, horizontal: Float): MotionRect {
        val travel = progress.coerceIn(0f, 1f)
        // GestureInput normalizes upward travel by .55 of the display height. Follow
        // that displacement instead of shrinking toward an almost stationary center.
        // A release into overview settles to `card`; it is not the finger's destination.
        val scale = 1f - .65f * travel
        val width = source.width * scale
        val height = source.height * scale
        val bottom = source.bottom - source.height * .55f * travel
        val centerX = (source.left + source.right) / 2f
        val x = horizontal.coerceIn(-1f, 1f) * source.height * .35f
        current = MotionRect(centerX - width / 2 + x, bottom - height,
            centerX + width / 2 + x, bottom)
        return current
    }
    fun beginSettlement() { start = current }
    fun settle(end: MotionRect, progress: Float, arc: Boolean = false): MotionRect {
        current = SurfaceGeometry.between(start, end, progress, arc)
        return current
    }
}
