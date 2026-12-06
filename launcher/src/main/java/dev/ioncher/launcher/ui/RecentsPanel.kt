package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import dev.ioncher.launcher.motion.RecentsAnimation
import dev.ioncher.launcher.motion.MotionRect
import dev.ioncher.launcher.motion.MotionTiming
import dev.ioncher.launcher.motion.OverviewGeometry
import dev.ioncher.launcher.motion.HistoryAnimation
import android.graphics.Bitmap
import android.widget.ImageView
import java.util.concurrent.ConcurrentHashMap

/** Card bounds are available immediately, including before the first layout pass. */
class RecentsPanel(context: Context) : FrameLayout(context), HistoryAnimation.Host {
    private data class Card(val id: Int, val source: Rect, val column: FrameLayout,
                            val slot: FrameLayout, val title: TextView, val image: ImageView,
                            val close: TextView?)
    private val slots = mutableListOf<Card>()
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val cards = LinearLayout(context)
    private var geometryChanged: (() -> Unit)? = null
    private var homeAction: (() -> Unit)? = null
    private var visibleTasks: ((List<Int>) -> Unit)? = null
    private val empty = TextView(context).apply {
        text = "Нет недавних приложений"; textSize = 18f; gravity = Gravity.CENTER
        setTextColor(Color.WHITE); visibility = GONE
    }
    private val labels = ConcurrentHashMap<String, CharSequence>()
    init {
        setBackgroundColor(0x73000000)
        visibility = GONE
        isClickable = true
        scroll.addView(cards, FrameLayout.LayoutParams(-2, -1))
        scroll.viewTreeObserver.addOnScrollChangedListener { geometryChanged?.invoke(); publishVisible() }
        addView(scroll, LayoutParams(-1, -1))
        addView(empty, LayoutParams(-1, -1))
        addView(TextView(context).apply {
            text = "Недавние"; textSize = 26f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(28), dp(48), 0, 0)
        }, LayoutParams(-1, dp(110), Gravity.TOP))
    }
    private fun viewport() = MotionRect(0f, 0f,
        (width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat(),
        (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat())

    private fun geometry(card: Card) = OverviewGeometry.card(viewport(), MotionRect(
        card.source.left.toFloat(), card.source.top.toFloat(),
        card.source.right.toFloat(), card.source.bottom.toFloat()))

    private fun arrangeCards() {
        val viewport = viewport()
        slots.forEach { card ->
            val bounds = geometry(card)
            card.column.layoutParams = LinearLayout.LayoutParams(viewport.width.toInt(), -1)
            card.slot.layoutParams = LayoutParams(bounds.width.toInt(), bounds.height.toInt()).apply {
                leftMargin = bounds.left.toInt(); topMargin = bounds.top.toInt()
            }
            card.title.layoutParams = LayoutParams(bounds.width.toInt(), dp(40)).apply {
                leftMargin = bounds.left.toInt(); topMargin = bounds.top.toInt() - dp(42)
            }
            card.close?.layoutParams = LayoutParams(dp(48), dp(40)).apply {
                leftMargin = bounds.right.toInt() - dp(48); topMargin = bounds.top.toInt() - dp(42)
            }
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        arrangeCards()
        post { geometryChanged?.invoke() }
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
        visibleTasks = visible
        homeAction = home
        cards.removeAllViews(); slots.clear()
        tasks.forEach { task ->
            val id = task.getInt("taskId")
            val app = task.getString("package").orEmpty()
            val column = FrameLayout(context)
            val title = TextView(context).apply {
                text = labels[app] ?: task.getString("title") ?: app
                textSize = 16f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL; maxLines = 1
            }
            val slot = FrameLayout(context).apply {
                contentDescription = "Открыть: ${title.text}"
                isFocusable = true
                background = GradientDrawable().apply { setColor(0xFF24242A.toInt()); cornerRadius = dp(28).toFloat() }
                clipToOutline = true
                setOnClickListener { select(id) }
            }
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            slot.addView(image, LayoutParams(-1, -1))
            val close = dismiss?.let { action -> TextView(context).apply {
                text = "×"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                contentDescription = "Закрыть: ${title.text}"; isFocusable = true
                setOnClickListener { action(id) }
            } }
            column.addView(slot); column.addView(title); close?.let(column::addView)
            slots += Card(id, Rect(requireNotNull(task.getParcelable("bounds", Rect::class.java))),
                column, slot, title, image, close)
            cards.addView(column)
        }
        findViewWithTag<View>("home")?.let(::removeView)
        addView(TextView(context).apply {
            tag = "home"; text = "На рабочий стол"; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); isFocusable = true; setOnClickListener { home() }
        }, LayoutParams(-1, dp(56), Gravity.BOTTOM).apply { bottomMargin = dp(45) })
        visibility = VISIBLE
        empty.visibility = if (tasks.isEmpty()) VISIBLE else GONE
        alpha = 0f
        scroll.scrollTo(0, 0)
        arrangeCards()
        post { publishVisible() }
    }
    fun labels(entries: Map<String, CharSequence>) { labels.putAll(entries) }
    override fun cardBounds(taskId: Int): Rect? {
        val index = slots.indexOfFirst { it.id == taskId }
        if (index < 0) return null
        val bounds = geometry(slots[index])
        val xy = IntArray(2); getLocationOnScreen(xy)
        val offset = index * viewport().width - scroll.scrollX + xy[0]
        return Rect((bounds.left + offset).toInt(), (bounds.top + xy[1]).toInt(),
            (bounds.right + offset).toInt(), (bounds.bottom + xy[1]).toInt())
    }
    override fun progress(value: Float) { alpha = MotionTiming.reveal(value, .15f, .85f) }
    private fun publishVisible() {
        val first = (scroll.scrollX / viewport().width.coerceAtLeast(1f)).toInt()
        visibleTasks?.invoke(slots.drop((first - 1).coerceAtLeast(0)).take(3).map { it.id })
    }
    override fun thumbnail(taskId: Int, image: Bitmap?) { slots.find { it.id == taskId }?.image?.setImageBitmap(image) }
    override fun removeTask(taskId: Int) {
        val card = slots.find { it.id == taskId } ?: return
        card.image.setImageDrawable(null)
        cards.removeView(card.column); slots.remove(card)
        empty.visibility = if (slots.isEmpty()) VISIBLE else GONE
        arrangeCards(); post { publishVisible() }
    }
    override fun hide() {
        visibility = GONE; slots.forEach { it.image.setImageDrawable(null) }
        slots.clear(); cards.removeAllViews(); homeAction = null; visibleTasks = null
    }
    override fun setOnGeometryChanged(callback: (() -> Unit)?) { geometryChanged = callback }
    override fun input(event: android.view.MotionEvent) {
        val xy = IntArray(2); getLocationOnScreen(xy)
        event.offsetLocation(-xy[0].toFloat(), -xy[1].toFloat())
        dispatchTouchEvent(event)
    }
    fun closeOverview(): Boolean { val action = homeAction ?: return false; action(); return true }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
