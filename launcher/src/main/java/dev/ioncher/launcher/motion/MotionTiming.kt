package dev.ioncher.launcher.motion

/** Time curves are only used after release. Finger tracking is never time-interpolated. */
object MotionTiming {
    fun emphasized(time: Float): Float = bezier(time, .18f, .78f, .22f, 1f)
    /** Window motion starts from rest; do not jump to high speed on the first frame. */
    fun window(time: Float): Float = bezier(time, .22f, 0f, .12f, 1f)

    fun bezier(time: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val x = time.coerceIn(0f, 1f)
        if (x == 0f || x == 1f) return x
        fun cubic(t: Float, a: Float, b: Float): Float {
            val u = 1f - t
            return 3f * u * u * t * a + 3f * u * t * t * b + t * t * t
        }
        var lo = 0f
        var hi = 1f
        repeat(18) {
            val t = (lo + hi) / 2f
            if (cubic(t, x1, x2) < x) lo = t else hi = t
        }
        return cubic((lo + hi) / 2f, y1, y2)
    }

    /** Cubic Hermite settlement: preserve release speed, stop at the destination, no overshoot. */
    fun settle(time: Float, initialSpeed: Float): Float {
        val t = time.coerceIn(0f, 1f)
        val speed = initialSpeed.coerceIn(0f, 3f)
        return ((speed - 2f) * t * t * t + (3f - 2f * speed) * t * t + speed * t)
            .coerceIn(0f, 1f)
    }

    fun reveal(value: Float, start: Float, end: Float): Float {
        val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
