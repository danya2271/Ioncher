package dev.ioncher.launcher.motion

import android.os.Handler
import android.os.Looper
import android.view.View
import java.lang.ref.WeakReference
import dev.ioncher.bridge.IHomeIconsReady

/** Main-thread, namespace-tagged leases; never change View alpha/visibility or icon bounds. */
object HomeIconVisibility {
    private data class Key(val recents: Boolean, val id: Long)
    private data class Lease(val packages: Set<String>, val ready: IHomeIconsReady?, val expiry: Runnable)
    private val main = Handler(Looper.getMainLooper())
    private val leases = linkedMapOf<Key, Lease>()
    // Reveal acknowledgements do not own hidden artwork. Keep them separate from leases.
    private data class Reveal(val ready: IHomeIconsReady, val expiry: Runnable)
    private val reveals = linkedMapOf<Key, Reveal>()
    // The Activity owns bind/unbind; don't retain its View if framework teardown is delayed.
    private var root = WeakReference<View>(null)
    private var update = WeakReference<((Set<String>) -> Unit)>(null)
    private var frameGeneration = 0L
    private fun hidden() = leases.values.flatMap { it.packages }.toSet()

    fun bind(view: View, changed: (Set<String>) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        root = WeakReference(view); update = WeakReference(changed)
        changed(hidden()); submittedFrame()
    }
    fun unbind(view: View) {
        if (root.get() !== view) return
        frameGeneration++; root.clear(); update.clear()
    }
    fun refresh() { update.get()?.invoke(hidden()); submittedFrame() }
    fun state(id: Long, recents: Boolean, packages: Array<String>, ready: IHomeIconsReady?) {
        val names = packages.toSet()
        main.post {
            val key = Key(recents, id)
            reveals.remove(key)?.let { main.removeCallbacks(it.expiry) }
            val previous = leases.remove(key)
            previous?.let { main.removeCallbacks(it.expiry) }
            if (names.isEmpty()) {
                if (ready != null && reveals.size < 16) {
                    val expiry = Runnable { reveals.remove(key) }
                    reveals[key] = Reveal(ready, expiry)
                    main.postDelayed(expiry, 2000)
                }
            } else {
                // At most eight window groups plus one bounded live-recents inventory.
                if (leases.size >= 16) return@post
                val expiry = Runnable { leases.remove(key); refresh() }
                // A heartbeat must not discard an initial frame acknowledgement still pending.
                leases[key] = Lease(names, ready ?: previous?.ready, expiry)
                main.postDelayed(expiry, if (recents) 15000L else 2000L)
            }
            refresh()
        }
    }
    private fun submittedFrame() {
        val view = root.get() ?: return
        val token = ++frameGeneration
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated || view.windowVisibility != View.VISIBLE) return
        val pending = leases.toMap()
        val pendingReveals = reveals.toMap()
        view.viewTreeObserver.registerFrameCommitCallback {
            main.post {
                if (token != frameGeneration || root.get() !== view) return@post
                pendingReveals.forEach { (key, reveal) ->
                    if (reveals[key] === reveal) {
                        reveals.remove(key); main.removeCallbacks(reveal.expiry)
                        runCatching { reveal.ready.ready(key.id) }
                    }
                }
                pending.forEach { (key, lease) ->
                    if (leases[key] === lease && lease.ready != null) {
                        // Consume once; refresh/onResume must not repeatedly ack this lease.
                        leases[key] = lease.copy(ready = null)
                        runCatching { lease.ready.ready(key.id) }
                    }
                }
            }
        }
        view.invalidate()
    }
    fun clear() {
        main.post {
            leases.values.forEach { main.removeCallbacks(it.expiry) }
            reveals.values.forEach { main.removeCallbacks(it.expiry) }
            leases.clear(); reveals.clear(); refresh()
        }
    }
}
