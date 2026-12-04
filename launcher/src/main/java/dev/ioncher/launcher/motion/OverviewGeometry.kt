package dev.ioncher.launcher.motion

/** One geometry contract for the first drag frame and the laid-out overview cards. */
object OverviewGeometry {
    fun card(viewport: MotionRect, source: MotionRect): MotionRect {
        val scale = minOf(viewport.width * .76f / source.width,
            viewport.height * .68f / source.height)
        val width = source.width * scale
        val height = source.height * scale
        val x = (viewport.left + viewport.right) / 2f
        val y = viewport.top + viewport.height * .48f
        return MotionRect(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
    }
}
