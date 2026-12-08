package dev.ioncher.launcher.motion

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pure pager policy: position in pages, velocity in pages/second. */
object OverviewPager {
    // Most recent is on the right. Pull right to reveal older cards on the left.
    fun stride(viewportWidth: Float) = (viewportWidth * .46f).coerceAtLeast(1f)
    fun offset(distance: Float, viewportWidth: Float): Float {
        val pages = abs(distance)
        val spread = if (distance < 0) pages.coerceAtMost(4f) * .56f
            else minOf(pages, 1f) * .30f + (pages - 1f).coerceIn(0f, 3f) * .085f
        return -kotlin.math.sign(distance) * spread * viewportWidth
    }
    fun scale(distance: Float) = 1f - distance.coerceIn(-2f, 3f) * .055f
    fun layer(distance: Float) = 100f - distance.coerceIn(-32f, 32f) * 2f
    fun homeSwipe(travel: Float, velocity: Float, height: Float) =
        travel < -height * .055f || (travel < -height * .015f && velocity < -700f)
    fun drag(position: Float, count: Int): Float {
        val last = (count - 1).coerceAtLeast(0).toFloat()
        return when {
            position < 0 -> position / (1 - position * 3) * .3f
            position > last -> last + (position - last) / (1 + (position - last) * 3) * .3f
            else -> position
        }
    }
    fun destination(position: Float, velocity: Float, count: Int): Int {
        val projected = position + velocity.coerceIn(-8f, 8f) * .18f
        val nearest = position.roundToInt()
        val target = if (abs(velocity) > .65f && projected.roundToInt() == nearest)
            nearest + if (velocity > 0) 1 else -1 else projected.roundToInt()
        return target.coerceIn(0, (count - 1).coerceAtLeast(0))
    }
    fun dismiss(travel: Float, velocity: Float, cardHeight: Float) =
        travel < -cardHeight * .22f || (travel < -cardHeight * .04f && velocity < -900f)
}
