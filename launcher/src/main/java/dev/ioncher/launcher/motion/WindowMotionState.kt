package dev.ioncher.launcher.motion

import dev.ioncher.bridge.NativeMotion

/** Analytic opening springs and finite quadratic closure; every channel carries its velocity. */
class WindowMotionState @JvmOverloads constructor(source: MotionRect, icon: MotionRect, opening: Boolean,
                        previous: WindowMotionState? = null, snapshot: DoubleArray? = null) {
    companion object { const val CLOSE_MILLIS = 260L; const val OPEN_MILLIS = 380L }
    private val state = DoubleArray(24)
    private val closing = !opening
    private val carryVelocity = previous != null || snapshot != null
    private var elapsed = 0.0
    private val initial: DoubleArray
    val bounds: MotionRect get() = MotionRect(value(0), value(1), value(2), value(3))
    // Keep the app opaque until it is close to icon size, and reveal a launch early.
    // The underlying channel (and its velocity) remains reversible.
    val alpha get() = NativeMotion.reveal(value(4).coerceIn(0f, 1f), 0f, .18f)
    val depth get() = value(5).coerceIn(0f, 1f)
    val radius get() = value(6).coerceIn(0f, 4096f)
    private fun value(channel: Int) = state[channel * 3].toFloat()

    init {
        val from = if (opening) icon else source
        val to = if (opening) source else icon
        val start = floatArrayOf(from.left, from.top, from.right, from.bottom,
            if (opening) 0f else 1f, if (opening) 0f else 1f,
            if (opening) minOf(icon.width, icon.height) * .22f else 0f, 0f)
        val end = floatArrayOf(to.left, to.top, to.right, to.bottom,
            if (opening) 1f else 0f, if (opening) 1f else 0f,
            if (opening) 0f else minOf(icon.width, icon.height) * .22f, 1f)
        for (i in start.indices) {
            state[i * 3] = previous?.state?.get(i * 3) ?: start[i].toDouble()
            state[i * 3 + 1] = previous?.state?.get(i * 3 + 1) ?: 0.0
            state[i * 3 + 2] = end[i].toDouble()
        }
        snapshot?.let {
            dev.ioncher.bridge.MotionSnapshot.validate(it)
            for (channel in 0..6) {
                state[channel * 3] = it[channel * 2]
                state[channel * 3 + 1] = it[channel * 2 + 1]
            }
            // Convert visible alpha back into the short reveal clock at adoption.
            val alpha = it[8]
            if (alpha > 0 && alpha < 1) {
                var lo = 0.0; var hi = 1.0
                repeat(32) { val t = (lo + hi) / 2; if (t * t * (3 - 2 * t) < alpha) lo = t else hi = t }
                val t = (lo + hi) / 2
                state[12] = .18 * t
                state[13] = (it[9] * .18 / (6 * t * (1 - t))).coerceIn(-100000.0, 100000.0)
            } else state[13] = 0.0
        }
        // Completion is a clock channel, not part of the carried visual pose.
        state[21] = 0.0; state[22] = 0.0
        initial = state.clone()
        if (closing) for (i in state.indices step 3) {
            val limit = 3 * (initial[i + 2] - initial[i]) / (CLOSE_MILLIS / 1000.0)
            initial[i + 1] = initial[i + 1].coerceIn(minOf(0.0, limit), maxOf(0.0, limit))
        }
    }
    fun step(seconds: Double) {
        val dt = seconds.coerceIn(0.0, 10.0)
        elapsed += dt
        if (closing) {
            NativeMotion.quadraticFrame(initial, elapsed, CLOSE_MILLIS / 1000.0, carryVelocity, state)
        } else {
            NativeMotion.springStep(state, dt, 5.2)
            if (elapsed >= OPEN_MILLIS / 1000.0) terminal()
        }
    }
    fun inheritDepth(previous: WindowMotionState) {
        state[15] = previous.state[15]; state[16] = previous.state[16]
        initial[15] = state[15]; initial[16] = state[16]
    }
    fun terminal() { for (i in state.indices step 3) { state[i] = state[i + 2]; state[i + 1] = 0.0 } }
    fun settled(): Boolean = if (closing) elapsed >= CLOSE_MILLIS / 1000.0 else state.indices.step(3).all {
        val tolerance = if (it / 3 in 4..5 || it / 3 == 7) .001 else .35
        kotlin.math.abs(state[it] - state[it + 2]) < tolerance &&
            kotlin.math.abs(state[it + 1]) < tolerance * 22
    }
}
