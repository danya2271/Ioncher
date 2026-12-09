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
        IconArtwork.draw(icon, canvas, width, height)
    }
    override fun verifyDrawable(who: Drawable) = who === icon || super.verifyDrawable(who)
}
