package dev.ioncher.launcher.motion

import dev.ioncher.bridge.NativeMotion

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
    private class FrameBuffers {
        val input = FloatArray(8)
        val rect = FloatArray(4)
        val pose = FloatArray(7)
        fun set(start: MotionRect, end: MotionRect) {
            input[0] = start.left; input[1] = start.top
            input[2] = start.right; input[3] = start.bottom
            input[4] = end.left; input[5] = end.top
            input[6] = end.right; input[7] = end.bottom
        }
    }
    // UI and animation loopers must not share mutable JNI scratch buffers.
    private val buffers = ThreadLocal.withInitial(::FrameBuffers)
    private fun scratch() = buffers.get() ?: FrameBuffers().also(buffers::set)

    fun between(start: MotionRect, end: MotionRect, progress: Float, arc: Boolean = false): MotionRect {
        if (!arc) {
            val frameBuffers = scratch()
            frameBuffers.set(start, end)
            val values = frameBuffers.rect
            NativeMotion.rect(frameBuffers.input, progress, false, 0f, values)
            return MotionRect(values[0], values[1], values[2], values[3])
        }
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
        val values = scratch().pose
        NativeMotion.pose(sourceWidth, sourceHeight, frame.left, frame.top,
            frame.right, frame.bottom, values)
        return SurfacePose(values[0], values[1], values[2], values[3], values[4], values[5], values[6])
    }

    fun followFinger(source: MotionRect, card: MotionRect, progress: Float, horizontal: Float): MotionRect {
        val frameBuffers = scratch()
        frameBuffers.set(source, card)
        val values = frameBuffers.rect
        NativeMotion.rect(frameBuffers.input, progress, true, horizontal, values)
        return MotionRect(values[0], values[1], values[2], values[3])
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
        current = SurfaceGeometry.followFinger(source, card, progress, horizontal)
        return current
    }
    fun beginSettlement() { start = current }
    fun settle(end: MotionRect, progress: Float, arc: Boolean = false): MotionRect {
        current = SurfaceGeometry.between(start, end, progress, arc)
        return current
    }
}
