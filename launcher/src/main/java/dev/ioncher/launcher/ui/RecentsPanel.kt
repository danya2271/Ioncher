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
import java.util.concurrent.ConcurrentHashMap

/** Card bounds are available immediately, including before the first layout pass. */
class RecentsPanel(context: Context) : FrameLayout(context), RecentsAnimation.Host {
    private data class Card(val id: Int, val source: Rect, val column: FrameLayout,
                            val slot: View, val title: TextView)
    private val slots = mutableListOf<Card>()
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val cards = LinearLayout(context)
    private var geometryChanged: (() -> Unit)? = null
    private var homeAction: (() -> Unit)? = null
    private val labels = ConcurrentHashMap<String, CharSequence>()
    init {
        setBackgroundColor(0x73000000)
        visibility = GONE
        isClickable = true
        scroll.addView(cards, FrameLayout.LayoutParams(-2, -1))
        scroll.viewTreeObserver.addOnScrollChangedListener { geometryChanged?.invoke() }
        addView(scroll, LayoutParams(-1, -1))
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
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        arrangeCards()
        post { geometryChanged?.invoke() }
    }
    override fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit) {
        homeAction = home
        cards.removeAllViews(); slots.clear()
        tasks.forEach { task ->
            val id = task.getInt("taskId")
            val app = task.getString("package").orEmpty()
            val column = FrameLayout(context)
            val title = TextView(context).apply {
                text = labels[app] ?: app
                textSize = 16f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL; maxLines = 1
            }
            val slot = FrameLayout(context).apply {
                contentDescription = "Открыть: ${title.text}"
                isFocusable = true
                background = GradientDrawable().apply { setColor(0xFF24242A.toInt()); cornerRadius = dp(28).toFloat() }
                setOnClickListener { select(id) }
            }
            column.addView(slot); column.addView(title)
            slots += Card(id, Rect(requireNotNull(task.getParcelable("bounds", Rect::class.java))),
                column, slot, title)
            cards.addView(column)
        }
        findViewWithTag<View>("home")?.let(::removeView)
        addView(TextView(context).apply {
            tag = "home"; text = "На рабочий стол"; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); isFocusable = true; setOnClickListener { home() }
        }, LayoutParams(-1, dp(56), Gravity.BOTTOM).apply { bottomMargin = dp(45) })
        visibility = VISIBLE
        alpha = 0f
        scroll.scrollTo(0, 0)
        arrangeCards()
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
    override fun hide() { visibility = GONE; slots.clear(); cards.removeAllViews(); homeAction = null }
    override fun setOnGeometryChanged(callback: (() -> Unit)?) { geometryChanged = callback }
    override fun input(event: android.view.MotionEvent) {
        val xy = IntArray(2); getLocationOnScreen(xy)
        event.offsetLocation(-xy[0].toFloat(), -xy[1].toFloat())
        dispatchTouchEvent(event)
    }
    fun closeOverview(): Boolean { val action = homeAction ?: return false; action(); return true }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
