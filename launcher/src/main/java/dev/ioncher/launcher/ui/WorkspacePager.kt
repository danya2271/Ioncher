package dev.ioncher.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import dev.ioncher.launcher.motion.NativeSpring
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** Finger tracking and interruptible settling share one position and one velocity. */
class WorkspacePager(context: Context) : FrameLayout(context) {
    var onPageChanged: (Int) -> Unit = {}
    var onPagePositionChanged: (Float) -> Unit = {}
    var onViewportChanged: (Int, Int) -> Unit = { _, _ -> }
    var currentPage = 0
        private set
    private var position = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragX = 0f
    private var origin = 0f
    private var dragging = false
    private var interrupted = false
    private var tracker: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val spring = NativeSpring { value -> position = value; arrange() }
    init {
        clipChildren = true
        clipToPadding = false
        isFocusable = false
        isClickable = true
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) post { if (isAttachedToWindow) onViewportChanged(width, height) }
    }
    fun setPage(page: Int, animate: Boolean = true) {
        if (childCount == 0) return
        currentPage = page.coerceIn(0, childCount - 1)
        onPageChanged(currentPage)
        if (animate) spring.animateTo(currentPage.toFloat()) else spring.snap(currentPage.toFloat())
    }
    private fun arrange() {
        onPagePositionChanged(position)
        for (i in 0 until childCount) {
            val page = getChildAt(i)
            page.translationX = (i - position) * width
            page.importantForAccessibility = if (i == currentPage && !dragging)
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        arrange()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            recycle()
            tracker = VelocityTracker.obtain()
            downX = event.x; downY = event.y; origin = position
            interrupted = abs(position - currentPage) > .001f
            spring.snap(position)
        }
        tracker?.addMovement(event)
        return try { super.dispatchTouchEvent(event) } finally {
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL) {
                // Children can consume the whole stream, including CANCEL sent by the drawer.
                if (!dragging && interrupted) spring.animateTo(currentPage.toFloat())
                recycle()
            }
        }
    }
    private fun startDrag(event: MotionEvent): Boolean {
        val dx = event.x - downX
        if (childCount <= 1 || abs(dx) <= slop || abs(dx) <= abs(event.y - downY) * 1.4f)
            return false
        dragging = true
        dragX = downX + sign(dx) * slop
        parent?.requestDisallowInterceptTouchEvent(true)
        follow(event.x)
        return true
    }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        when (event.actionMasked) {
            // Catch a moving page so tapping it cannot launch an icon in mid-flight.
            MotionEvent.ACTION_DOWN -> interrupted
            MotionEvent.ACTION_MOVE -> startDrag(event)
            else -> false
        }

    private fun follow(x: Float) {
        val value = origin - (x - dragX) / width.coerceAtLeast(1)
        val bounded = value.coerceIn(0f, (childCount - 1).coerceAtLeast(0).toFloat())
        // Smooth edge resistance, with a derivative of one at the boundary.
        val excess = value - bounded
        val resisted = excess / (1f + abs(excess) / .18f)
        spring.snap(bounded + resisted)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging && event.actionMasked == MotionEvent.ACTION_MOVE) startDrag(event)
        if (dragging) when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> follow(event.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                val cancel = event.actionMasked != MotionEvent.ACTION_UP
                if (!cancel) follow(event.x)
                tracker?.computeCurrentVelocity(1000)
                val velocity = if (cancel) 0f else
                    (-(tracker?.xVelocity ?: 0f) / width.coerceAtLeast(1)).coerceIn(-3f, 3f)
                val page = if (cancel) currentPage else (position + velocity * .12f).roundToInt()
                currentPage = page.coerceIn(0, childCount - 1)
                onPageChanged(currentPage)
                spring.flingTo(currentPage.toFloat(), velocity)
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) recycle()
            }
        } else if (event.actionMasked == MotionEvent.ACTION_UP && !interrupted) performClick()
        return true
    }
    private fun recycle() {
        tracker?.recycle(); tracker = null; dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    override fun performClick(): Boolean = super.performClick()
    fun releaseResources() { recycle(); spring.close() }
    override fun onDetachedFromWindow() { releaseResources(); super.onDetachedFromWindow() }
}
