package dev.ioncher.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.sign

/** Launcher-local drag; the rendered sheet and the finger use the same travel. */
class DrawerGestureLayout(context: Context) : FrameLayout(context) {
    var progress = 0f
    var canSwipe: (downY: Float, deltaY: Float) -> Boolean = { _, _ -> false }
    var drag: (Float) -> Unit = {}
    var release: (Float, Float) -> Unit = { _, _ -> }
    var hold: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragY = 0f
    private var initial = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null

    internal val workspaceTouch = WorkspaceTouch(this)
    override fun dispatchTouchEvent(event: MotionEvent) = workspaceTouch.dispatch(event, ::dispatchNormal)

    // Observe exactly once, including UP/CANCEL when a child disallows interception.
    private fun dispatchNormal(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            recycle()
            downX = event.x; downY = event.y
            tracker = VelocityTracker.obtain()
        }
        tracker?.addMovement(event)
        return try { super.dispatchTouchEvent(event) } finally {
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL) recycle()
        }
    }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE || event.pointerCount != 1) return false
        val dy = event.y - downY
        if (abs(dy) <= slop || abs(dy) <= abs(event.x - downX) * 1.5f ||
            !canSwipe(downY, dy)) return false
        initial = progress
        dragY = downY + sign(dy) * slop
        dragging = true
        hold()
        parent?.requestDisallowInterceptTouchEvent(true)
        drag(valueAt(event.y))
        return true
    }
    private fun valueAt(y: Float) =
        (initial - (y - dragY) / height.coerceAtLeast(1)).coerceIn(0f, 1f)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> drag(valueAt(event.y))
            MotionEvent.ACTION_UP -> {
                val value = valueAt(event.y)
                drag(value)
                tracker?.computeCurrentVelocity(1000)
                val velocity = -(tracker?.yVelocity ?: 0f) / height.coerceAtLeast(1)
                release(value, velocity.coerceIn(-4f, 4f))
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                // Cancellation restores the pre-drag endpoint, not a new fling.
                release(initial, 0f)
                dragging = false
            }
        }
        return true
    }
    private fun recycle() {
        tracker?.recycle(); tracker = null; dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    override fun onDetachedFromWindow() { recycle(); super.onDetachedFromWindow() }
}
