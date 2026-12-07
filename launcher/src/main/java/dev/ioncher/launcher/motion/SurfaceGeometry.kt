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
        val frameBuffers = scratch()
        frameBuffers.set(start, end)
        val values = frameBuffers.rect
        NativeMotion.between(frameBuffers.input, progress, arc, values)
        return MotionRect(values[0], values[1], values[2], values[3])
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

    fun overview(viewport: MotionRect, source: MotionRect): MotionRect {
        val frameBuffers = scratch()
        frameBuffers.set(viewport, source)
        NativeMotion.overview(frameBuffers.input, frameBuffers.rect)
        val values = frameBuffers.rect
        return MotionRect(values[0], values[1], values[2], values[3])
    }
}

/** Keeps the last presented rectangle across finger-up and retargets. */
class SurfaceTrack(private val source: MotionRect) {
    private var currentLeft = source.left
    private var currentTop = source.top
    private var currentRight = source.right
    private var currentBottom = source.bottom
    val current: MotionRect get() = MotionRect(currentLeft, currentTop, currentRight, currentBottom)
    private var start = source
    val settlementStart get() = start

    fun drag(card: MotionRect, progress: Float): MotionRect {
        return SurfaceGeometry.between(source, card, progress).also(::record)
    }
    /** Finger travel remains responsive beyond the overview size; no hard .65 endpoint. */
    fun dragFollowing(card: MotionRect, progress: Float, horizontal: Float): MotionRect {
        return SurfaceGeometry.followFinger(source, card, progress, horizontal).also(::record)
    }
    fun beginSettlement() { start = current }
    fun offsetSettlement(x: Float, y: Float) {
        start = MotionRect(start.left + x, start.top + y, start.right + x, start.bottom + y)
    }
    fun record(frame: MotionRect) = record(frame.left, frame.top, frame.right, frame.bottom)
    fun record(left: Float, top: Float, right: Float, bottom: Float) {
        currentLeft = left; currentTop = top; currentRight = right; currentBottom = bottom
    }
    fun settle(end: MotionRect, progress: Float, arc: Boolean = false): MotionRect {
        return SurfaceGeometry.between(start, end, progress, arc).also(::record)
    }
}
