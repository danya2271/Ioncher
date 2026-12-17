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
import dev.ioncher.launcher.motion.RecentsAnimation
import dev.ioncher.launcher.motion.afterOverviewFrame
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** One pager coordinate controls both actual Views and the live window geometry. */
class RecentsPanel(context: Context) : FrameLayout(context), HistoryAnimation.Host, RecentsAnimation.PreviewHost {
    private data class Card(val id: Int, val source: Rect, val column: FrameLayout,
                            val slot: FrameLayout, val title: TextView, val image: ImageView,
                            val close: TextView, var dismissible: Boolean, var live: Boolean = false,
                            var distance: Float = 0f, var reflow: Float = 0f,
                            var dismissY: Float = 0f,
                            var dismissTimeout: Runnable? = null)
    private val slots = mutableListOf<Card>()
    private val labels = ConcurrentHashMap<String, CharSequence>()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var geometryChanged: (() -> Unit)? = null
    private var homeAction: (() -> Unit)? = null
    private var selectAction: ((Int) -> Unit)? = null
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
    private var reflow: FrameMotion? = null
    private var reflowRemaining = 0f
    private var liveEntry = false
    private var entryMotion = false
    private var entry = 1f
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
            card.close.layoutParams = LayoutParams(dp(48), dp(40)).apply {
                leftMargin = bounds.right.toInt() - dp(48); topMargin = bounds.top.toInt() - dp(42)
            }
        }
        render()
    }
    private fun render(notifyGeometry: Boolean = true) {
        val v = viewport()
        for (index in slots.indices) {
            val card = slots[index]
            val distance = index - position + card.reflow * reflowRemaining
            card.distance = distance
            card.column.pivotX = v.width / 2; card.column.pivotY = v.height / 2
            card.column.translationX = OverviewPager.offset(distance, v.width)
            card.column.translationY = card.dismissY + v.height * .09f * (1f - entry)
            card.column.scaleX = OverviewPager.scale(distance) * (1f - .14f * (1f - entry))
            card.column.scaleY = card.column.scaleX
            card.column.translationZ = OverviewPager.layer(distance)
        }
        if (notifyGeometry) {
            geometryChanged?.invoke()
            publishVisible()
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh); arrangeCards()
    }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Reparenting can change the window origin even when the viewport size is the same.
        geometryChanged?.invoke()
    }
    override fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit) {
        showCards(tasks, select, null, home, null, live = true)
    }
    override fun showHistory(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: (Int) -> Unit,
                             home: () -> Unit, visible: (List<Int>) -> Unit) {
        val live = tasks.any { it.getBoolean("live", false) }
        showCards(tasks, select, dismiss, home, visible, live)
    }
    override fun adoptHistory(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: (Int) -> Unit,
                              home: () -> Unit, visible: (List<Int>) -> Unit) {
        selectAction = select; dismissAction = dismiss; homeAction = home; visibleTasks = visible
        returningHome = false; liveEntry = false; entryMotion = true; entry = 1f
        val wanted = tasks.map { it.getInt("taskId") }.toSet()
        val previous = slots.associateBy { it.id }
        val selected = slots.getOrNull(OverviewPager.destination(position, 0f, slots.size))?.id
        val oldDistances = slots.associate { it.id to it.distance }
        slots.filter { it.id !in wanted }.forEach(::discardCard)
        slots.clear()
        tasks.forEach { task -> slots += previous[task.getInt("taskId")] ?: createCard(task) }
        position = slots.indexOfFirst { it.id == selected }.takeIf { it >= 0 }?.toFloat()
            ?: position.coerceIn(0f, (slots.size - 1).coerceAtLeast(0).toFloat())
        slots.forEach { it.dismissible = true; it.close.visibility = VISIBLE; it.slot.alpha = 1f }
        visibility = VISIBLE; alpha = 1f
        lastVisible = emptyList() // Retry missing thumbnails with the new session's commands.
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        animateReflow(oldDistances)
        arrangeCards()
    }
    private fun showCards(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: ((Int) -> Unit)?,
                          home: () -> Unit, visible: ((List<Int>) -> Unit)?, live: Boolean) {
        val retainedAlpha = if (live && liveEntry) alpha else 0f
        hide()
        liveEntry = live
        selectAction = select; homeAction = home; dismissAction = dismiss; visibleTasks = visible
        entryMotion = !live && dismiss != null
        entry = if (entryMotion) 0f else 1f
        tasks.forEach { task ->
            val card = createCard(task)
            card.live = live && (dismiss == null || task.getBoolean("live", false))
            if (card.live) card.slot.alpha = 0f
            slots += card
        }
        position = 0f; visibility = VISIBLE; alpha = retainedAlpha
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        arrangeCards()
    }
    private fun createCard(task: Bundle): Card {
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
            setOnClickListener { if (id !in dismissed) selectAction?.invoke(id) }
        }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        slot.addView(image, LayoutParams(-1, -1))
        val dismissible = !task.getBoolean("live", false)
        val close = TextView(context).apply {
            text = "×"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            contentDescription = "Закрыть: ${title.text}"; isFocusable = true
            visibility = if (dismissAction != null && dismissible) VISIBLE else GONE
            setOnClickListener { slots.firstOrNull { it.id == id }?.let(::animateDismiss) }
        }
        column.addView(slot); column.addView(title); column.addView(close)
        addView(column, 0)
        return Card(id, Rect(requireNotNull(task.getParcelable("bounds", Rect::class.java))), column, slot, title, image, close, dismissible)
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
        if (returningHome || alpha <= 0f) false else super.dispatchTouchEvent(event)
    override fun returningHome() {
        returningHome = true; releaseTouch()
        // A tap can interrupt a snap or reflow. Keep the buffer aligned with the
        // sampled on-screen bounds until the real window covers the card.
        snap?.close(); snap = null
        reflow?.close(); reflow = null
    }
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
                    moveCard(it, minOf(0f, event.getY(i) - downY))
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
        else if (dismissAction != null && touchCard?.dismissible == true && touchCard?.id !in dismissed) 2 else 0
    private fun settleTouch(cancelled: Boolean) {
        tracker?.computeCurrentVelocity(1000, 8000f)
        if (axis == 2) touchCard?.let { card ->
            val velocity = if (cancelled) 0f else tracker?.getYVelocity(pointer) ?: 0f
            if (!cancelled && OverviewPager.dismiss(card.dismissY, velocity, geometry(card).height))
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
        if (card.id in dismissed || !card.dismissible || dismissAction == null) return
        dismissed += card.id
        settleCard(card, -viewport().height, true)
    }
    private fun settleCard(card: Card, target: Float, dismiss: Boolean) {
        cardMotions.remove(card.id)?.close()
        val start = card.dismissY
        val startAlpha = card.column.alpha
        cardMotions[card.id] = FrameMotion { fraction ->
            moveCard(card, start + (target - start) * fraction)
            if (dismiss) card.column.alpha = startAlpha * (1f - fraction)
            if (fraction == 1f && dismiss) {
                // A rejected task request must not leave an invisible, untappable card.
                val timeout = Runnable {
                    card.dismissTimeout = null
                    if (slots.contains(card) && dismissed.remove(card.id)) settleCard(card, 0f, false)
                }
                card.dismissTimeout = timeout
                postDelayed(timeout, 1500)
                dismissAction?.invoke(card.id)
            }
            if (!dismiss && card.column.alpha < 1f) card.column.alpha = startAlpha + (1f - startAlpha) * fraction
        }.also { it.start(if (dismiss) 240 else 280) }
    }
    fun labels(entries: Map<String, CharSequence>) { labels.putAll(entries) }
    private fun screenBounds(card: Card): Rect {
        val slot = card.slot.layoutParams as LayoutParams
        val column = card.column
        val scale = column.scaleX
        val x = column.translationX + column.pivotX * (1 - scale)
        val y = column.translationY + column.pivotY * (1 - scale)
        return Rect((slot.leftMargin * scale + x).roundToInt(), (slot.topMargin * scale + y).roundToInt(),
            ((slot.leftMargin + slot.width) * scale + x).roundToInt(),
            ((slot.topMargin + slot.height) * scale + y).roundToInt())
    }
    override fun cardBounds(taskId: Int): Rect? {
        val card = slots.firstOrNull { it.id == taskId } ?: return null
        val xy = IntArray(2); getLocationOnScreen(xy)
        return screenBounds(card).apply { offset(xy[0], xy[1]) }
    }
    override fun cardRadius(taskId: Int): Float? = slots.firstOrNull { it.id == taskId }
        ?.let { dp(28) * it.column.scaleX }
    override fun showLivePreviews() { slots.forEach { if (it.live) it.slot.alpha = 1f } }
    override fun hideLivePreviews() { slots.forEach { if (it.live) it.slot.alpha = 0f } }
    override fun previewFrameSubmitted(submitted: (Boolean) -> Unit) = afterOverviewFrame(submitted)
    private fun entryOffset() = viewport().height * .09f * (1f - entry)
    override fun progress(value: Float) {
        alpha = if (entryMotion) MotionTiming.reveal(value, 0f, .85f) else MotionTiming.reveal(value, .15f, .85f)
        if (entryMotion) {
            entry = value.coerceIn(0f, 1f)
            render(false)
        }
    }
    private fun moveCard(card: Card, offset: Float) {
        card.dismissY = offset
        card.column.translationY = offset + entryOffset()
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
        val previousPosition = position
        val anchor = OverviewPager.destination(position, 0f, slots.size)
        val distances = slots.associate { it.id to it.distance }
        if (touchCard === card) releaseTouch()
        discardCard(card); slots.remove(card)
        position = (anchor - if (index < anchor) 1 else 0).coerceIn(0, (slots.size - 1).coerceAtLeast(0)).toFloat()
        if (pointer >= 0) downPosition += position - previousPosition
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        animateReflow(distances)
    }
    private fun animateReflow(distances: Map<Int, Float>) {
        snap?.close(); snap = null
        reflow?.close(); reflow = null
        slots.forEachIndexed { index, card ->
            val distance = index - position
            card.reflow = (distances[card.id] ?: distance) - distance
        }
        if (slots.none { kotlin.math.abs(it.reflow) > .0001f }) {
            reflowRemaining = 0f
            render()
            return
        }
        reflow = FrameMotion { fraction ->
            reflowRemaining = 1f - fraction
            render()
        }.also { it.start(250) { dev.ioncher.bridge.NativeMotion.quadratic(it) } }
    }
    private fun discardCard(card: Card) {
        card.dismissTimeout?.let(::removeCallbacks)
        cardMotions.remove(card.id)?.close()
        card.image.setImageDrawable(null); removeView(card.column)
        thumbnails.remove(card.id); dismissed.remove(card.id)
    }
    override fun hide() {
        snap?.close(); snap = null; reflow?.close(); reflow = null; reflowRemaining = 0f
        releaseTouch()
        visibility = GONE; slots.forEach(::discardCard)
        slots.clear(); dismissed.clear(); position = 0f
        thumbnails.evictAll()
        returningHome = false; liveEntry = false; entryMotion = false; entry = 1f
        selectAction = null; homeAction = null; dismissAction = null; visibleTasks = null; lastVisible = emptyList()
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
