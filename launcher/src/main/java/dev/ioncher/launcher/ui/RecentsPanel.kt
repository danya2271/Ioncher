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

/** Overview cards are hit targets for live task surfaces supplied by the Shell bridge. */
class RecentsPanel(context: Context) : FrameLayout(context), RecentsAnimation.Host {
    private val slots = mutableMapOf<Int, View>()
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(44), 0, dp(44), 0)
    }
    private val cards = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private var geometryChanged: (() -> Unit)? = null
    private var homeAction: (() -> Unit)? = null
    init {
        setBackgroundColor(0x88000000.toInt())
        visibility = GONE
        isClickable = true
        addView(TextView(context).apply {
            text = "Недавние"; textSize = 28f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(28), dp(60), 0, 0)
        }, LayoutParams(-1, dp(120), Gravity.TOP))
        scroll.addView(cards)
        scroll.viewTreeObserver.addOnScrollChangedListener { geometryChanged?.invoke() }
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> geometryChanged?.invoke() }
        addView(scroll, LayoutParams(-1, -1).apply { topMargin = dp(130); bottomMargin = dp(130) })
    }
    override fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit) {
        homeAction = home
        cards.removeAllViews(); slots.clear()
        val screen = resources.displayMetrics
        val cardWidth = (screen.widthPixels * .73f).toInt()
        tasks.forEach { task ->
            val id = task.getInt("taskId")
            val app = task.getString("package").orEmpty()
            val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val title = TextView(context).apply {
                text = runCatching { context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(app, 0)) }.getOrDefault(app)
                textSize = 16f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                setPadding(dp(4), 0, 0, 0)
            }
            column.addView(title, LinearLayout.LayoutParams(-1, dp(44)))
            val slot = FrameLayout(context).apply {
                contentDescription = "Открыть: ${title.text}"
                isFocusable = true
                background = GradientDrawable().apply { setColor(0xFF24242A.toInt()); cornerRadius = dp(28).toFloat() }
                setOnClickListener { select(id) }
            }
            slots[id] = slot
            column.addView(slot, LinearLayout.LayoutParams(-1, 0, 1f))
            cards.addView(column, LinearLayout.LayoutParams(cardWidth, -1).apply { marginEnd = dp(20) })
        }
        val old = findViewWithTag<View>("home")
        if (old != null) removeView(old)
        addView(TextView(context).apply {
            tag = "home"; text = "На рабочий стол"; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); isFocusable = true; setOnClickListener { home() }
        }, LayoutParams(-1, dp(56), Gravity.BOTTOM).apply { bottomMargin = dp(45) })
        visibility = VISIBLE
        scroll.scrollTo(0, 0)
    }
    override fun cardBounds(taskId: Int): Rect? = slots[taskId]?.let { view ->
        if (view.width == 0) null else {
            val xy = IntArray(2); view.getLocationOnScreen(xy)
            Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
        }
    }
    override fun progress(value: Float) { alpha = (value / .3f).coerceIn(0f, 1f) }
    override fun hide() { visibility = GONE; slots.clear(); cards.removeAllViews(); homeAction = null }
    override fun setOnGeometryChanged(callback: (() -> Unit)?) { geometryChanged = callback }
    override fun input(event: android.view.MotionEvent) {
        val xy = IntArray(2)
        getLocationOnScreen(xy)
        event.offsetLocation(-xy[0].toFloat(), -xy[1].toFloat())
        dispatchTouchEvent(event)
    }
    fun closeOverview(): Boolean {
        val action = homeAction ?: return false
        action()
        return true
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
