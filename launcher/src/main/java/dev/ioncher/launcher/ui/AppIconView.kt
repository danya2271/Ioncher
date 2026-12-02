package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider

/** Rounded square icons without changing the provider's artwork or profile badge. */
class AppIconView(context: Context, source: Drawable, private val work: Boolean) : View(context) {
    private val icon = source.constantState?.newDrawable(resources)?.mutate() ?: source
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.width * .235f)
            }
        }
        clipToOutline = true
        elevation = resources.displayMetrics.density * 1.5f
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = width.coerceAtMost(height)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), size * .235f, size * .235f, plate)
        if (icon is AdaptiveIconDrawable && !work) {
            // Draw adaptive layers directly so the system's circular mask isn't baked in.
            icon.background?.let { it.setBounds(0, 0, width, height); it.draw(canvas) }
            val inset = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
            icon.foreground?.let {
                it.setBounds(-inset, -inset, width + inset, height + inset)
                it.draw(canvas)
            }
        } else {
            // Badged drawables are kept intact, including the work-profile badge.
            val inset = if (work) 0 else (size * .07f).toInt()
            icon.setBounds(inset, inset, width - inset, height - inset)
            icon.draw(canvas)
        }
    }
}
