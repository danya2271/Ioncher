package dev.ioncher.launcher.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** An in-window popover. Adding it must not cancel the finger still on the icon. */
internal class IconMenu(private val root: DrawerGestureLayout) {
    private val context = root.context
    private fun dp(value: Int) = (value * resourcesDensity).toInt()
    private val resourcesDensity = context.resources.displayMetrics.density
    private val ink = 0xff20242c.toInt()
    private val blue = 0xff005ed1.toInt()
    private val red = 0xffb52b32.toInt()
    private var overlay: FrameLayout? = null
    val visible get() = overlay != null
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun text(value: String, size: Float, color: Int = ink) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER_VERTICAL
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }
    fun dismiss(): Boolean {
        val old = overlay ?: return false
        overlay = null; root.removeView(old)
        return true
    }
    inner class Content(private val column: LinearLayout) {
        fun item(title: String, symbol: String, destructive: Boolean = false, action: () -> Unit) {
            val color = if (destructive) red else ink
            row(title, SymbolView(context, symbol, color), color, action)
        }
        fun row(title: String, icon: View, color: Int = ink, action: () -> Unit): LinearLayout {
            val line = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; isFocusable = true; contentDescription = title
                background = RippleDrawable(ColorStateList.valueOf(0x19000000), null, shape(Color.WHITE, 12))
                setPadding(dp(12), 0, dp(12), 0)
                addView(icon, LinearLayout.LayoutParams(dp(23), dp(23)).apply { marginEnd = dp(13) })
                addView(text(title, 14f, color), LinearLayout.LayoutParams(0, -1, 1f))
                setOnClickListener { dismiss(); action() }
            }
            column.addView(line, LinearLayout.LayoutParams(-1, dp(46)))
            return line
        }
        fun divider() {
            column.addView(View(context).apply { setBackgroundColor(0x16000000) },
                LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(10), dp(4), dp(10), dp(4)) })
        }
        fun pinPreview(title: String, app: String, drawable: Drawable, place: (View, View) -> Unit,
                       automatic: () -> Unit) {
            val icon = AppIconView(context, drawable, false)
            val preview = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                isFocusable = true; filterTouchesWhenObscured = true; contentDescription = title
                addView(icon, LinearLayout.LayoutParams(dp(64), dp(64)))
                addView(text(title, 17f).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD },
                    LinearLayout.LayoutParams(-1, dp(32)))
                addView(text(app, 12f, 0xff636975.toInt()).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, dp(20)))
                setOnLongClickListener { place(this, icon); true }
            }
            column.addView(preview, LinearLayout.LayoutParams(-1, dp(130)))
            column.addView(text("Удерживайте значок и перетащите его на рабочий стол", 14f).apply {
                gravity = Gravity.CENTER; maxLines = 3; setPadding(dp(12), 0, dp(12), 0)
            }, LinearLayout.LayoutParams(-1, dp(62)))
            column.addView(text("Добавить автоматически", 15f, Color.WHITE).apply {
                gravity = Gravity.CENTER; background = shape(blue, 22); isFocusable = true
                filterTouchesWhenObscured = true
                setOnClickListener { dismiss(); automatic() }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(8),dp(6),dp(8),0) })
            column.addView(text("Отмена", 15f, blue).apply {
                gravity = Gravity.CENTER; isFocusable = true; setOnClickListener { dismiss() }
            }, LinearLayout.LayoutParams(-1, dp(48)))
        }
    }
    fun show(anchor: View?, title: String, build: Content.() -> Unit) {
        dismiss()
        val frame = FrameLayout(context).apply {
            isClickable = true; elevation = dp(24).toFloat()
            setOnClickListener { dismiss() }
            if (anchor == null) setBackgroundColor(0x46000000)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6))
            if (anchor != null) addView(text(title, 13f, 0xff636975.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD; setPadding(dp(12), 0, dp(12), 0)
            }, LinearLayout.LayoutParams(-1, dp(36)))
        }
        Content(column).build()
        val panel = ScrollView(context).apply {
            background = shape(0xfff7f8fc.toInt(), 22); clipToOutline = true; elevation = dp(10).toFloat()
            isClickable = true; isVerticalScrollBarEnabled = false
            addView(column, FrameLayout.LayoutParams(-1, -2))
            accessibilityPaneTitle = title
        }
        val viewport = Rect(); root.getWindowVisibleDisplayFrame(viewport)
        val xy = IntArray(2); root.getLocationOnScreen(xy); viewport.offset(-xy[0], -xy[1]); viewport.inset(dp(10), dp(10))
        val width = minOf(dp(if (anchor == null) 340 else 252), viewport.width().coerceAtLeast(1))
        val rect = Rect(); anchor?.getGlobalVisibleRect(rect)
        val above = rect.top - viewport.top - dp(8); val below = viewport.bottom - rect.bottom - dp(8)
        val limit = if (anchor == null) viewport.height() else maxOf(above, below, dp(160)).coerceAtMost(viewport.height())
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(limit.coerceAtLeast(1), View.MeasureSpec.AT_MOST))
        val height = panel.measuredHeight
        val x = if (anchor == null) viewport.centerX() else rect.centerX()
        val left = (x - width / 2).coerceIn(viewport.left, maxOf(viewport.left, viewport.right - width))
        val top = when {
            anchor == null -> viewport.bottom - height
            above >= height || above > below -> rect.top - dp(8) - height
            else -> rect.bottom + dp(8)
        }.coerceIn(viewport.top, maxOf(viewport.top, viewport.bottom - height))
        frame.addView(panel, FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = left; topMargin = top
        })
        overlay = frame; root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        panel.pivotX = (x - left).toFloat(); panel.pivotY = if (anchor == null || top < rect.top) height.toFloat() else 0f
        panel.alpha = 0f; panel.scaleX = .92f; panel.scaleY = .92f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(145).start()
    }
}
