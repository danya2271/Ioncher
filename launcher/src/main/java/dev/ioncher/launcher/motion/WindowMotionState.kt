package dev.ioncher.launcher.motion

import dev.ioncher.bridge.AnimationSettings
import dev.ioncher.bridge.WindowTrajectory

/** Launcher fallback shares the numeric trajectory used by Shell's compositor clock. */
class WindowMotionState @JvmOverloads constructor(source: MotionRect, icon: MotionRect, opening: Boolean,
                        previous: WindowMotionState? = null, snapshot: DoubleArray? = null) {
    private val settings: AnimationSettings = previous?.settings ?: AnimationPreferences.current
    companion object {
        const val CLOSE_MILLIS = WindowTrajectory.CLOSE_MILLIS
        const val OPEN_MILLIS = WindowTrajectory.OPEN_MILLIS
    }
    private val trajectory: WindowTrajectory = WindowTrajectory(floatArrayOf(source.left, source.top, source.right, source.bottom),
        floatArrayOf(icon.left, icon.top, icon.right, icon.bottom), opening, snapshot ?: previous?.trajectory?.snapshot(),
        previous?.trajectory?.wallpaperInset() ?: if (opening) 0f else settings.closingInset(),
        previous?.trajectory?.wallpaperVelocity() ?: 0f, previous != null || snapshot != null, settings)
    val bounds get() = MotionRect(trajectory.value(0).toFloat(), trajectory.value(1).toFloat(),
        trajectory.value(2).toFloat(), trajectory.value(3).toFloat())
    val alpha get() = trajectory.alpha()
    val depth get() = trajectory.depth()
    val radius get() = trajectory.radius()
    fun step(seconds: Double) = trajectory.step(seconds)
    fun inheritDepth(previous: WindowMotionState) = trajectory.inheritDepth(previous.trajectory)
    fun terminal() = trajectory.terminal()
    fun settled() = trajectory.settled()
}
