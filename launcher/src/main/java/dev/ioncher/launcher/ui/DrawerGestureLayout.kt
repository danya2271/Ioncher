package dev.ioncher.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/** Launcher-local vertical drag. Children keep taps, long presses and normal scrolling. */
class DrawerGestureLayout(context: Context) : FrameLayout(context) {
    var progress = 0f
    var canSwipe: (downY: Float, deltaY: Float) -> Boolean = { _, _ -> false }
    var drag: (Float) -> Unit = {}
    var release: (Float, Float) -> Unit = { _, _ -> }
    var hold: () -> Unit = {}
    var settle: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var initial = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(event) }
                downX = event.x; downY = event.y; initial = progress
                dragging = false
                hold()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - downY
                if (abs(dy) > slop && abs(dy) > abs(event.x - downX) * 1.5f && canSwipe(downY, dy)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    // The intercepting MOVE cancels the child; the next event may already be UP.
                    drag((initial - dy / (height.coerceAtLeast(1) * 0.65f)).coerceIn(0f, 1f))
                    return true
                }
                tracker?.addMovement(event)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.recycle(); tracker = null
                settle()
            }
        }
        return false
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        tracker?.addMovement(event)
        val travel = height.coerceAtLeast(1) * 0.65f
        val value = (initial - (event.y - downY) / travel).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> drag(value)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val velocity = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0f
                    else -(tracker?.yVelocity ?: 0f) / travel
                release(value, velocity.coerceIn(-8f, 8f))
                tracker?.recycle(); tracker = null; dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()
    override fun onDetachedFromWindow() {
        tracker?.recycle(); tracker = null
        super.onDetachedFromWindow()
    }
}
