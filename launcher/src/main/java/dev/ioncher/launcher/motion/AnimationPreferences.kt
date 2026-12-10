package dev.ioncher.launcher.motion

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import dev.ioncher.bridge.AnimationSettings
import dev.ioncher.launcher.bridge.BridgeState
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Changes publish one in-memory profile. Disk and Binder stay off the animation frame path. */
object AnimationPreferences {
    private data class Snapshot(val values: AnimationSettings, val revision: Long)
    @Volatile private var snapshot = Snapshot(AnimationSettings.DEFAULT, 0)
    private var preferences: SharedPreferences? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val queued = AtomicBoolean()

    val current: AnimationSettings get() = snapshot.values

    @Synchronized fun initialize(context: Context) {
        if (preferences != null) return
        val prefs = context.applicationContext.getSharedPreferences("animations", Context.MODE_PRIVATE)
        val defaults = AnimationSettings.DEFAULT
        val values = AnimationSettings(
            prefs.getInt("opening_zoom", defaults.openingZoom()).coerceIn(0, AnimationSettings.MAX_ZOOM),
            prefs.getInt("closing_zoom", defaults.closingZoom()).coerceIn(0, AnimationSettings.MAX_ZOOM),
            prefs.getInt("blur", defaults.blur()).coerceIn(0, AnimationSettings.MAX_BLUR),
            prefs.getInt("speed", defaults.speed()).coerceIn(AnimationSettings.MIN_SPEED, AnimationSettings.MAX_SPEED),
        )
        preferences = prefs
        snapshot = Snapshot(values, SystemClock.elapsedRealtimeNanos())
    }

    @Synchronized fun update(values: AnimationSettings) {
        val prefs = checkNotNull(preferences)
        if (snapshot.values == values) return
        snapshot = Snapshot(values, SystemClock.elapsedRealtimeNanos())
        prefs.edit().putInt("opening_zoom", values.openingZoom()).putInt("closing_zoom", values.closingZoom())
            .putInt("blur", values.blur()).putInt("speed", values.speed()).apply()
        publish()
    }

    /** Read once at attach. Revision also orders this initial read against queued live changes. */
    fun wire(): LongArray {
        val (v, revision) = snapshot
        return longArrayOf(revision, v.openingZoom().toLong(), v.closingZoom().toLong(), v.blur().toLong(), v.speed().toLong())
    }

    private fun publish() {
        if (!queued.compareAndSet(false, true)) return
        worker.execute {
            val sent = snapshot
            val v = sent.values
            try {
                BridgeState.systemUi?.setAnimationSettings(sent.revision, v.openingZoom(), v.closingZoom(), v.blur(), v.speed())
            } catch (_: android.os.RemoteException) {
                // Reconnect reads the latest snapshot, including changes made offline.
            } finally {
                queued.set(false)
                if (snapshot !== sent) publish()
            }
        }
    }
}
