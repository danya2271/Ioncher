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

/** Page positions follow the finger; one spring settles or reverses the current fling. */
class WorkspacePager(context: Context) : FrameLayout(context) {
    var onPageChanged: (Int) -> Unit = {}
    var onViewportChanged: (Int, Int) -> Unit = { _, _ -> }
    var currentPage = 0
        private set
    private var position = 0f
    private var downX = 0f
    private var downY = 0f
    private var origin = 0f
    private var dragging = false
    private var interrupted = false
    private var gestureStarted = false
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
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(event)
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                val dx = event.x - downX
                if (childCount > 1 && abs(dx) > slop && abs(dx) > abs(event.y - downY) * 1.4f) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    follow(event.x)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (interrupted) spring.animateTo(currentPage.toFloat())
                recycle()
            }
        }
        return false
    }
    private fun begin(event: MotionEvent) {
        tracker?.recycle()
        tracker = VelocityTracker.obtain().also { it.addMovement(event) }
        downX = event.x; downY = event.y; origin = position; dragging = false
        interrupted = abs(position - currentPage) > .001f
        gestureStarted = true
        spring.snap(position)
    }
    private fun follow(x: Float) {
        val value = origin - (x - downX) / width.coerceAtLeast(1)
        val bounded = value.coerceIn(0f, (childCount - 1).coerceAtLeast(0).toFloat())
        spring.snap(bounded + (value - bounded) * .18f)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !gestureStarted) begin(event)
        if (!dragging) {
            val dx = event.x - downX
            if (event.actionMasked == MotionEvent.ACTION_MOVE && childCount > 1 &&
                abs(dx) > slop && abs(dx) > abs(event.y - downY) * 1.4f) {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
            } else {
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    if (interrupted) spring.animateTo(currentPage.toFloat())
                    recycle()
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
                return true
            }
        }
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> follow(event.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                follow(event.x)
                tracker?.computeCurrentVelocity(1000)
                val velocity = -(tracker?.xVelocity ?: 0f) / width.coerceAtLeast(1)
                val page = if (event.actionMasked == MotionEvent.ACTION_CANCEL) currentPage
                    else (position + velocity.coerceIn(-4f, 4f) * .16f).roundToInt()
                currentPage = page.coerceIn(0, childCount - 1)
                onPageChanged(currentPage)
                recycle()
                spring.flingTo(currentPage.toFloat(),
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0f else velocity.coerceIn(-4f, 4f))
            }
        }
        return true
    }
    private fun recycle() {
        tracker?.recycle(); tracker = null; dragging = false; gestureStarted = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    override fun performClick(): Boolean = super.performClick()
    fun releaseResources() { recycle(); spring.close() }
    override fun onDetachedFromWindow() { releaseResources(); super.onDetachedFromWindow() }
}
