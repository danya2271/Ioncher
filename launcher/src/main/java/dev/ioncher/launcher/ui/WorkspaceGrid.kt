package dev.ioncher.launcher.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.graphics.Rect

/** A fixed page, measured from the viewport. Cells never scroll or extend below the dock. */
class WorkspaceGrid(context: Context, val columns: Int, val rows: Int) : ViewGroup(context) {
    init {
        require(columns > 0 && rows > 0)
        clipChildren = false
        clipToPadding = false
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val availableW = (w - paddingLeft - paddingRight).coerceAtLeast(0)
        val availableH = (h - paddingTop - paddingBottom).coerceAtLeast(0)
        for (i in 0 until childCount) {
            val col = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) columns - 1 - i % columns else i % columns
            val row = i / columns
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec((col + 1) * availableW / columns - col * availableW / columns,
                    MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((row + 1) * availableH / rows - row * availableH / rows,
                    MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, h)
    }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        for (i in 0 until childCount) {
            val col = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) columns - 1 - i % columns else i % columns
            val row = i / columns
            getChildAt(i).layout(paddingLeft + col * w / columns, paddingTop + row * h / rows,
                paddingLeft + (col + 1) * w / columns, paddingTop + (row + 1) * h / rows)
        }
    }
    override fun generateDefaultLayoutParams() = LayoutParams(-1, -1)
    fun cellAt(x: Float, y: Float): Int {
        val w = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val h = (height - paddingTop - paddingBottom).coerceAtLeast(1)
        var column = (((x - paddingLeft) / w) * columns).toInt().coerceIn(0, columns - 1)
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) column = columns - 1 - column
        val row = (((y - paddingTop) / h) * rows).toInt().coerceIn(0, rows - 1)
        return row * columns + column
    }
    fun cellBounds(index: Int): Rect {
        val column = if (layoutDirection == View.LAYOUT_DIRECTION_RTL)
            columns - 1 - index % columns else index % columns
        val row = index / columns
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        return Rect(paddingLeft + column * w / columns, paddingTop + row * h / rows,
            paddingLeft + (column + 1) * w / columns, paddingTop + (row + 1) * h / rows)
    }
}
