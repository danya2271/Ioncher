package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.View

/** Keep the platform mask, aspect ratio, adaptive safe zone and profile badge intact. */
class AppIconView(context: Context, source: Drawable, private val work: Boolean) : View(context) {
    private val icon = source.constantState?.newDrawable(resources)?.mutate() ?: source
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        icon.callback = this
    }
    var transitionHidden = false
        set(value) { if (field != value) { field = value; invalidate() } }
    override fun onDraw(canvas: Canvas) {
        if (transitionHidden) return
        super.onDraw(canvas)
        val intrinsicWidth = icon.intrinsicWidth.takeIf { it > 0 } ?: width
        val intrinsicHeight = icon.intrinsicHeight.takeIf { it > 0 } ?: height
        val scale = minOf(width.toFloat() / intrinsicWidth, height.toFloat() / intrinsicHeight)
        val w = (intrinsicWidth * scale).toInt()
        val h = (intrinsicHeight * scale).toInt()
        val x = (width - w) / 2
        val y = (height - h) / 2
        icon.setBounds(x, y, x + w, y + h)
        icon.draw(canvas)
    }
    override fun verifyDrawable(who: Drawable) = who === icon || super.verifyDrawable(who)
}
