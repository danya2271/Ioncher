package dev.ioncher.launcher.motion

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver

/** Wait for a replacement buffer from this ViewRoot without blocking either looper. */
internal fun View.afterOverviewFrame(submitted: (Boolean) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    val observer = viewTreeObserver
    if (!isAttachedToWindow || !observer.isAlive) {
        submitted(false)
        return
    }
    val accelerated = isHardwareAccelerated
    var sent = false // Main only; the HWUI callback can come from another thread.
    lateinit var finish: (Boolean) -> Unit
    val committed = Runnable { main.post { finish(true) } }
    // Software windows have no HWUI callback. Post after the draw traversal instead.
    val drawn = ViewTreeObserver.OnDrawListener { committed.run() }
    val timeout = Runnable { finish(false) }
    finish = complete@ { ready ->
        if (sent) return@complete
        sent = true
        main.removeCallbacks(timeout)
        if (observer.isAlive) {
            if (accelerated) observer.unregisterFrameCommitCallback(committed)
            else observer.removeOnDrawListener(drawn)
        }
        submitted(ready && observer === viewTreeObserver && isShown && windowVisibility == View.VISIBLE)
    }
    if (accelerated) observer.registerFrameCommitCallback(committed)
    else observer.addOnDrawListener(drawn)
    // Being attached is not proof of a frame. Keep the live layer until recovery.
    main.postDelayed(timeout, 240)
    invalidate()
}
