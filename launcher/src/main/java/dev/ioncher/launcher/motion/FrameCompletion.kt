package dev.ioncher.launcher.motion

/** Owner-looper gate: only SystemUI's committed endpoint can normally release Shell. */
class FrameCompletion(private val complete: (Boolean) -> Unit) {
    private var done = false
    fun surfaceCommitted() { finish(false) }
    fun timeout() { finish(true) }
    fun cancel() { done = true }
    private fun finish(timedOut: Boolean) {
        if (done) return
        done = true
        complete(timedOut)
    }
}
