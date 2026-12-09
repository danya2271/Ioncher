package dev.ioncher.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import dev.ioncher.bridge.IconArtworkSpec

/** One painter for HOME and the transition payload: preserve mask, badge and aspect ratio. */
object IconArtwork {
    fun draw(icon: Drawable, canvas: Canvas, width: Int, height: Int) {
        val iw = icon.intrinsicWidth.takeIf { it > 0 } ?: width
        val ih = icon.intrinsicHeight.takeIf { it > 0 } ?: height
        val scale = minOf(width.toFloat() / iw, height.toFloat() / ih)
        val w = (iw * scale).toInt(); val h = (ih * scale).toInt()
        icon.setBounds((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        icon.draw(canvas)
    }
    @JvmOverloads
    fun render(source: Drawable, resources: android.content.res.Resources? = null): Bitmap {
        val state = requireNotNull(source.constantState) { "Icon has no independent drawable state" }
        val icon = (if (resources != null) state.newDrawable(resources) else state.newDrawable()).mutate()
        val previous = android.graphics.Rect(icon.bounds)
        val bitmap = Bitmap.createBitmap(IconArtworkSpec.SIZE, IconArtworkSpec.SIZE, Bitmap.Config.ARGB_8888)
        try {
            draw(icon, Canvas(bitmap), bitmap.width, bitmap.height)
            return requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false))
        } finally { icon.bounds = previous; bitmap.recycle() }
    }
}
