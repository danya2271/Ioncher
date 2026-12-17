package dev.ioncher.launcher.ui

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** Keep the original stream on the tile until a *held* finger actually moves. */
internal class WorkspaceTouch(root: DrawerGestureLayout) {
    private val slop = ViewConfiguration.get(root.context).scaledTouchSlop
    private var x = 0f
    private var y = 0f
    private var held: (() -> Unit)? = null
    private var pressing = false
    private var dragging = false
    var onDrag: (Float, Float, Boolean, Boolean) -> Unit = { _, _, _, _ -> }
    var onCancel: () -> Unit = {}

    fun arm(view: View, start: () -> Unit) {
        if (!pressing || dragging) return // Keyboard and accessibility long-clicks just open the menu.
        view.parent?.requestDisallowInterceptTouchEvent(true)
        held = start
    }

    fun cancel() {
        val active = dragging || held != null
        pressing = false; held = null; dragging = false
        if (active) onCancel()
    }

    fun dispatch(event: MotionEvent, normal: (MotionEvent) -> Boolean): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            cancel()
            x = event.x; y = event.y; pressing = true
        }
        val cancelled = action == MotionEvent.ACTION_CANCEL || event.pointerCount != 1 ||
            ((held != null || dragging) && event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0)
        val end = cancelled || action == MotionEvent.ACTION_UP
        if (cancelled) pressing = false
        val start = held
        if (!end && start != null && action == MotionEvent.ACTION_MOVE) {
            val dx = event.x - x; val dy = event.y - y
            if (dx * dx + dy * dy > slop * slop) {
                // Release the pressed/ripple state before removing a menu or closing the drawer.
                held = null
                val cancel = MotionEvent.obtain(event).apply { this.action = MotionEvent.ACTION_CANCEL }
                try { normal(cancel) } finally { cancel.recycle() }
                dragging = true
                start()
            }
        }
        if (dragging) {
            if (end) { dragging = false; pressing = false }
            onDrag(event.x, event.y, end, cancelled)
            return true
        }
        if (end) {
            if (cancelled && held != null) onCancel()
            held = null; pressing = false
        }
        return normal(event)
    }
}
