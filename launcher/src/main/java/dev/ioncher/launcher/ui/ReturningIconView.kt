package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View

/** Artwork crossfade over the live app window at its actual screen-space destination. */
class ReturningIconView(context: Context) : View(context) {
    private var app: String? = null
    private var drawable: Drawable? = null
    private val bounds = Rect()
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        visibility = INVISIBLE
    }
    fun frame(packageName: String, source: Drawable?, screenBounds: Rect?, opacity: Float) {
        if (screenBounds == null || source == null) {
            visibility = INVISIBLE
            drawable = null
            app = null
            return
        }
        if (app != packageName || drawable == null) {
            drawable = source.constantState?.newDrawable(resources)?.mutate() ?: source
            app = packageName
        }
        val origin = IntArray(2)
        getLocationOnScreen(origin)
        bounds.set(screenBounds)
        bounds.offset(-origin[0], -origin[1])
        alpha = opacity.coerceIn(0f, 1f)
        visibility = VISIBLE
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val icon = drawable ?: return
        // Preserve non-square legacy artwork rather than stretching it into the window crop.
        val w = icon.intrinsicWidth.coerceAtLeast(1)
        val h = icon.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(bounds.width().toFloat() / w, bounds.height().toFloat() / h)
        val dw = (w * scale).toInt()
        val dh = (h * scale).toInt()
        icon.setBounds(bounds.centerX() - dw / 2, bounds.centerY() - dh / 2,
            bounds.centerX() + (dw + 1) / 2, bounds.centerY() + (dh + 1) / 2)
        icon.draw(canvas)
    }
}
