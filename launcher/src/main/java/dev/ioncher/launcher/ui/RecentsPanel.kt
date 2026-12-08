package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.util.LruCache
import dev.ioncher.bridge.NativeMotion
import dev.ioncher.bridge.ThumbnailSpec
import dev.ioncher.launcher.motion.FrameMotion
import dev.ioncher.launcher.motion.HistoryAnimation
import dev.ioncher.launcher.motion.MotionRect
import dev.ioncher.launcher.motion.MotionTiming
import dev.ioncher.launcher.motion.OverviewGeometry
import dev.ioncher.launcher.motion.OverviewPager
import java.util.concurrent.ConcurrentHashMap

/** One pager coordinate controls both actual Views and the live window geometry. */
class RecentsPanel(context: Context) : FrameLayout(context), HistoryAnimation.Host {
    private data class Card(val id: Int, val source: Rect, val column: FrameLayout,
                            val slot: FrameLayout, val title: TextView, val image: ImageView,
                            val close: TextView?, val live: Boolean)
    private val slots = mutableListOf<Card>()
    private val labels = ConcurrentHashMap<String, CharSequence>()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var geometryChanged: (() -> Unit)? = null
    private var homeAction: (() -> Unit)? = null
    private var dismissAction: ((Int) -> Unit)? = null
    private var visibleTasks: ((List<Int>) -> Unit)? = null
    private var lastVisible = emptyList<Int>()
    private val thumbnails = object : LruCache<Int, Bitmap>(ThumbnailSpec.CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }
    private var position = 0f
    private var axis = 0 // 0 undecided, 1 horizontal, 2 dismiss, 3 HOME
    private var bottomGesture = false
    private var returningHome = false
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f
    private var downPosition = 0f
    private var touchCard: Card? = null
    private var tracker: VelocityTracker? = null
    private var snap: FrameMotion? = null
    private val cardMotions = mutableMapOf<Int, FrameMotion>()
    private val dismissed = mutableSetOf<Int>()
    private val empty = TextView(context).apply {
        text = "Нет недавних приложений"; textSize = 18f; gravity = Gravity.CENTER
        setTextColor(Color.WHITE); visibility = GONE
    }
    private val home = TextView(context).apply {
        text = "На рабочий стол"; textSize = 16f; gravity = Gravity.CENTER
        setTextColor(Color.WHITE); isFocusable = true
        setOnClickListener { closeOverview() }
    }
    init {
        setBackgroundColor(0x40000000)
        visibility = GONE; isClickable = true
        clipChildren = false; clipToPadding = false
        addView(empty, LayoutParams(-1, -1))
        addView(home, LayoutParams(-1, dp(56), Gravity.BOTTOM).apply { bottomMargin = dp(32) })
    }
    private fun viewport() = MotionRect(0f, 0f,
        (width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat(),
        (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat())
    private fun geometry(card: Card) = OverviewGeometry.card(viewport(), MotionRect(
        card.source.left.toFloat(), card.source.top.toFloat(),
        card.source.right.toFloat(), card.source.bottom.toFloat()))
    private fun arrangeCards() {
        val v = viewport()
        slots.forEach { card ->
            val bounds = geometry(card)
            card.column.layoutParams = LayoutParams(v.width.toInt(), v.height.toInt())
            card.slot.layoutParams = LayoutParams(bounds.width.toInt(), bounds.height.toInt()).apply {
                leftMargin = bounds.left.toInt(); topMargin = bounds.top.toInt()
            }
            card.title.layoutParams = LayoutParams(bounds.width.toInt() - dp(48), dp(40)).apply {
                leftMargin = bounds.left.toInt(); topMargin = bounds.top.toInt() - dp(42)
            }
            card.close?.layoutParams = LayoutParams(dp(48), dp(40)).apply {
                leftMargin = bounds.right.toInt() - dp(48); topMargin = bounds.top.toInt() - dp(42)
            }
        }
        render()
    }
    private fun render() {
        val v = viewport()
        slots.forEachIndexed { index, card ->
            val distance = index - position
            card.column.pivotX = v.width / 2; card.column.pivotY = v.height / 2
            card.column.translationX = OverviewPager.offset(distance, v.width)
            card.column.scaleX = OverviewPager.scale(distance)
            card.column.scaleY = card.column.scaleX
            card.column.translationZ = OverviewPager.layer(distance)
        }
        geometryChanged?.invoke()
        publishVisible()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh); arrangeCards()
    }
    override fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit) {
        showCards(tasks, select, null, home, null)
    }
    override fun showHistory(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: (Int) -> Unit,
                             home: () -> Unit, visible: (List<Int>) -> Unit) {
        showCards(tasks, select, dismiss, home, visible)
    }
    private fun showCards(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: ((Int) -> Unit)?,
                          home: () -> Unit, visible: ((List<Int>) -> Unit)?) {
        hide()
        homeAction = home; dismissAction = dismiss; visibleTasks = visible
        returningHome = false
        tasks.forEach { task ->
            val id = task.getInt("taskId"); val app = task.getString("package").orEmpty()
            val column = FrameLayout(context).apply { clipChildren = false }
            val title = TextView(context).apply {
                text = labels[app] ?: task.getString("title") ?: app
                textSize = 16f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL; maxLines = 1
            }
            val slot = FrameLayout(context).apply {
                contentDescription = "Открыть: ${title.text}"; isFocusable = true
                background = GradientDrawable().apply {
                    setColor(0xFF24242A.toInt()); cornerRadius = dp(28).toFloat()
                }
                clipToOutline = true
                setOnClickListener { if (id !in dismissed) select(id) }
            }
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            slot.addView(image, LayoutParams(-1, -1))
            val live = task.getBoolean("live", false)
            val close = dismiss?.takeUnless { live }?.let { TextView(context).apply {
                text = "×"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                contentDescription = "Закрыть: ${title.text}"; isFocusable = true
                setOnClickListener { slots.firstOrNull { it.id == id }?.let(::animateDismiss) }
            } }
            column.addView(slot); column.addView(title); close?.let(column::addView)
            slots += Card(id, Rect(requireNotNull(task.getParcelable("bounds", Rect::class.java))),
                column, slot, title, image, close, live)
            addView(column, 0)
        }
        position = 0f; visibility = VISIBLE; alpha = 0f
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        arrangeCards()
    }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snap?.close(); snap = null
                pointer = event.getPointerId(0); axis = 0
                downX = event.x; downY = event.y; downPosition = position
                bottomGesture = downY >= viewport().height - dp(40)
                touchCard = slots.sortedByDescending { it.column.translationZ }.firstOrNull { card ->
                    screenBounds(card).contains(event.x.toInt(), event.y.toInt())
                }
                tracker?.recycle(); tracker = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                val i = event.findPointerIndex(pointer)
                if (i < 0) return false
                val dx = event.getX(i) - downX; val dy = event.getY(i) - downY
                if (axis == 0 && maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) > slop) {
                    axis = chooseAxis(dx, dy)
                }
                if (axis != 0) { parent?.requestDisallowInterceptTouchEvent(true); return true }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                settleTouch(true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Background owns its own stream; leave it intact for onTouchEvent.
                if (touchCard != null) {
                    if (snap == null && kotlin.math.abs(position - position.toInt()) > .001f) snapTo(0f)
                    releaseTouch()
                }
            }
        }
        return false
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        if (returningHome) false else super.dispatchTouchEvent(event)
    override fun returningHome() { returningHome = true; releaseTouch() }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        tracker?.addMovement(event)
        val i = event.findPointerIndex(pointer)
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP || i < 0) {
            settleTouch(true); return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (axis == 0) {
                    val dx = event.getX(i) - downX; val dy = event.getY(i) - downY
                    if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) > slop)
                        axis = chooseAxis(dx, dy)
                }
                if (axis == 1) {
                    position = OverviewPager.drag(downPosition + (event.getX(i) - downX) /
                        OverviewPager.stride(viewport().width), slots.size)
                    render()
                } else if (axis == 2) touchCard?.let {
                    it.column.translationY = minOf(0f, event.getY(i) - downY)
                }
            }
            MotionEvent.ACTION_UP -> {
                val emptyTap = axis == 0 && touchCard == null &&
                    kotlin.math.abs(event.x - downX) <= slop && kotlin.math.abs(event.y - downY) <= slop
                val goHome = axis == 3 && OverviewPager.homeSwipe(event.y - downY,
                    run { tracker?.computeCurrentVelocity(1000, 8000f); tracker?.getYVelocity(pointer) ?: 0f }, viewport().height)
                settleTouch(false)
                if (emptyTap || goHome) closeOverview()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> settleTouch(true)
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private fun chooseAxis(dx: Float, dy: Float): Int =
        if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) 1
        else if (bottomGesture || touchCard == null) 3
        else if (dismissAction != null && touchCard?.live != true) 2 else 0
    private fun settleTouch(cancelled: Boolean) {
        tracker?.computeCurrentVelocity(1000, 8000f)
        if (axis == 2) touchCard?.let { card ->
            val velocity = if (cancelled) 0f else tracker?.getYVelocity(pointer) ?: 0f
            if (!cancelled && OverviewPager.dismiss(card.column.translationY, velocity, geometry(card).height))
                animateDismiss(card)
            else settleCard(card, 0f, false)
        } else if (axis != 3) snapTo(if (cancelled) 0f else (tracker?.getXVelocity(pointer) ?: 0f) /
            OverviewPager.stride(viewport().width))
        releaseTouch()
    }
    private fun releaseTouch() {
        tracker?.recycle(); tracker = null; pointer = -1; axis = 0; touchCard = null
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    private fun snapTo(velocity: Float) {
        snap?.close()
        val target = OverviewPager.destination(position, velocity, slots.size).toFloat()
        val state = doubleArrayOf(position.toDouble(), velocity.toDouble(), target.toDouble())
        var last = 0f
        snap = FrameMotion { fraction ->
            NativeMotion.springStep(state, ((fraction - last) * .65).coerceAtLeast(0.0), 4.5)
            last = fraction
            position = if (fraction == 1f) target else state[0].toFloat()
            render()
        }.also { it.start(650) { fraction -> fraction } }
    }
    private fun animateDismiss(card: Card) {
        if (card.id in dismissed || dismissAction == null) return
        dismissed += card.id
        settleCard(card, -viewport().height, true)
    }
    private fun settleCard(card: Card, target: Float, dismiss: Boolean) {
        cardMotions.remove(card.id)?.close()
        val start = card.column.translationY
        cardMotions[card.id] = FrameMotion { fraction ->
            card.column.translationY = start + (target - start) * fraction
            if (dismiss) card.column.alpha = 1f - fraction
            if (fraction == 1f && dismiss) dismissAction?.invoke(card.id)
        }.also { it.start(if (dismiss) 240 else 280) }
    }
    fun labels(entries: Map<String, CharSequence>) { labels.putAll(entries) }
    private fun screenBounds(card: Card): Rect {
        val b = geometry(card); val v = viewport(); val scale = card.column.scaleX
        val x = card.column.translationX + v.width / 2 * (1 - scale)
        val y = card.column.translationY + v.height / 2 * (1 - scale)
        return Rect((b.left * scale + x).toInt(), (b.top * scale + y).toInt(),
            (b.right * scale + x).toInt(), (b.bottom * scale + y).toInt())
    }
    override fun cardBounds(taskId: Int): Rect? {
        val card = slots.firstOrNull { it.id == taskId } ?: return null
        val xy = IntArray(2); getLocationOnScreen(xy)
        return screenBounds(card).apply { offset(xy[0], xy[1]) }
    }
    override fun progress(value: Float) {
        if (value == 0f && returningHome) returningHome = false
        alpha = MotionTiming.reveal(value, .15f, .85f)
    }
    private fun publishVisible() {
        val first = position.toInt()
        val next = slots.drop((first - 1).coerceAtLeast(0)).take(3).map { it.id }
        if (next != lastVisible) {
            lastVisible = next
            slots.forEach { it.image.setImageBitmap(if (it.id in next) thumbnails[it.id] else null) }
            visibleTasks?.invoke(next.filter { thumbnails[it] == null })
        }
    }
    override fun thumbnail(taskId: Int, image: Bitmap?) {
        val card = slots.find { it.id == taskId } ?: return
        if (image != null) thumbnails.put(taskId, image)
        if (taskId in lastVisible) card.image.setImageBitmap(image)
    }
    override fun removeTask(taskId: Int) {
        val card = slots.find { it.id == taskId } ?: return
        val index = slots.indexOf(card)
        cardMotions.remove(taskId)?.close()
        card.image.setImageDrawable(null); removeView(card.column); slots.remove(card)
        thumbnails.remove(taskId)
        dismissed.remove(taskId)
        if (index < position) position = (position - 1).coerceAtLeast(0f)
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        arrangeCards(); snapTo(0f)
    }
    override fun hide() {
        snap?.close(); snap = null; cardMotions.values.forEach { it.close() }; cardMotions.clear(); releaseTouch()
        visibility = GONE; slots.forEach { it.image.setImageDrawable(null); removeView(it.column) }
        slots.clear(); dismissed.clear(); position = 0f
        thumbnails.evictAll()
        returningHome = false
        homeAction = null; dismissAction = null; visibleTasks = null; lastVisible = emptyList()
    }
    override fun setOnGeometryChanged(callback: (() -> Unit)?) { geometryChanged = callback }
    override fun input(event: MotionEvent) {
        val receiver = if (returningHome) parent as? android.view.View ?: return else this
        val xy = IntArray(2); receiver.getLocationOnScreen(xy)
        event.offsetLocation(-xy[0].toFloat(), -xy[1].toFloat())
        receiver.dispatchTouchEvent(event)
    }
    fun closeOverview(): Boolean {
        val action = homeAction ?: return false
        if (!returningHome) { returningHome(); action() }
        return true
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
