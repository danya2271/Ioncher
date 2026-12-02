package dev.ioncher.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Small original line icons; no font glyphs or private platform icon resources. */
class SymbolView(context: Context, private val symbol: String, color: Int = Color.WHITE) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24 * scale) / 2, (height - 24 * scale) / 2)
        canvas.scale(scale, scale)
        when (symbol) {
            "search" -> {
                canvas.drawCircle(10.5f, 10.5f, 6f, pen)
                canvas.drawLine(15f, 15f, 20f, 20f, pen)
            }
            "close" -> {
                canvas.drawLine(7f, 7f, 17f, 17f, pen)
                canvas.drawLine(17f, 7f, 7f, 17f, pen)
            }
            "chevron" -> canvas.drawPath(Path().apply {
                moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
            }, pen)
            "plus" -> {
                canvas.drawLine(12f, 5f, 12f, 19f, pen)
                canvas.drawLine(5f, 12f, 19f, 12f, pen)
            }
            "grid" -> for (row in 0..1) for (col in 0..1) {
                val x = 4f + col * 9
                val y = 4f + row * 9
                canvas.drawRoundRect(x, y, x + 6, y + 6, 1.5f, 1.5f, pen)
            }
            "home" -> {
                canvas.drawPath(Path().apply {
                    moveTo(3f, 11f); lineTo(12f, 4f); lineTo(21f, 11f)
                    moveTo(6f, 10f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 10f)
                }, pen)
            }
            "photo" -> {
                canvas.drawRoundRect(3f, 4f, 21f, 20f, 3f, 3f, pen)
                canvas.drawCircle(8f, 9f, 1.5f, pen)
                canvas.drawPath(Path().apply {
                    moveTo(4f, 18f); lineTo(11f, 12f); lineTo(16f, 17f); lineTo(20f, 13f)
                }, pen)
            }
            "spark" -> canvas.drawPath(Path().apply {
                moveTo(12f, 2f); lineTo(14.5f, 9.5f); lineTo(22f, 12f)
                lineTo(14.5f, 14.5f); lineTo(12f, 22f); lineTo(9.5f, 14.5f)
                lineTo(2f, 12f); lineTo(9.5f, 9.5f); close()
            }, pen)
            else -> {
                canvas.drawCircle(12f, 12f, 7f, pen)
                canvas.drawLine(12f, 10f, 12f, 16f, pen)
                canvas.drawPoint(12f, 7f, pen)
            }
        }
        canvas.restore()
    }
}
