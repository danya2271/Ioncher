package dev.ioncher.launcher.motion

/** One geometry contract for the first drag frame and the laid-out overview cards. */
object OverviewGeometry {
    fun card(viewport: MotionRect, source: MotionRect): MotionRect {
        return SurfaceGeometry.overview(viewport, source)
    }
}
