package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceControl
import dev.ioncher.bridge.IRecentsSession
import dev.ioncher.bridge.Protocol
import java.io.Closeable

/** App-side copies animate disposable wrappers. SystemUI alone finishes Shell ownership. */
class RecentsAnimation : Closeable {
    interface Host {
        fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit)
        fun cardBounds(taskId: Int): Rect?
        fun progress(value: Float)
        fun hide()
        fun setOnGeometryChanged(callback: (() -> Unit)?)
    }
    companion object {
        @Volatile var host: Host? = null
        var iconTarget: ((String) -> Rect?)? = null
    }
    private data class Task(val id: Int, val app: String, val leash: SurfaceControl,
                            val bounds: Rect)
    private val main = Handler(Looper.getMainLooper())
    private var id = 0L
    private var session: IRecentsSession? = null
    private val tasks = mutableListOf<Task>()
    private var spring: NativeSpring? = null
    private var transaction: SurfaceControl.Transaction? = null
    private var destination = Protocol.GESTURE_DRAG
    private var renderedProgress = 0f
    private var finishing = false
    fun start(sessionId: Long, input: Array<Bundle>, commands: IRecentsSession) {
        main.post {
            closeCurrent(true)
            id = sessionId
            session = commands
            destination = Protocol.GESTURE_DRAG
            finishing = false
            for (task in input) {
                val leash = task.getParcelable("leash", SurfaceControl::class.java) ?: continue
                val bounds = task.getParcelable("bounds", Rect::class.java)
                if (bounds == null) { leash.release(); continue }
                if (!leash.isValid || bounds.isEmpty) { leash.release(); continue }
                tasks += Task(task.getInt("taskId"), task.getString("package").orEmpty(), leash, Rect(bounds))
            }
            val ui = host
            if (ui == null || tasks.isEmpty()) { closeCurrent(true); return@post }
            ui.show(input.toList(), { selected ->
                runCatching { session?.launchTask(id, selected) }
            }, {
                destination = Protocol.GESTURE_HOME
                spring?.animateTo(1f)
            })
            ui.setOnGeometryChanged { if (session != null) frame(renderedProgress) }
            transaction = SurfaceControl.Transaction()
            spring = NativeSpring(::frame)
            spring?.snap(0f)
        }
    }
    fun progress(sessionId: Long, value: Float, target: Int) {
        main.post {
            if (sessionId != id || session == null) return@post
            val progress = value.coerceIn(0f, 1f)
            destination = target
            when (target) {
                Protocol.GESTURE_DRAG -> spring?.snap(progress)
                Protocol.GESTURE_HOME -> spring?.animateTo(1f)
                Protocol.GESTURE_RECENTS -> spring?.animateTo(.65f)
                Protocol.GESTURE_CANCEL -> spring?.animateTo(0f)
            }
        }
    }
    private fun frame(raw: Float) {
        val p = raw.coerceIn(0f, 1f)
        renderedProgress = p
        val ui = host ?: run { closeCurrent(true); return }
        ui.progress(p)
        val tx = transaction ?: return
        try {
            for (task in tasks) {
                if (!task.leash.isValid) continue
                val card = ui.cardBounds(task.id) ?: Rect(
                    (task.bounds.width() * .16f).toInt(), (task.bounds.height() * .17f).toInt(),
                    (task.bounds.width() * .84f).toInt(), (task.bounds.height() * .83f).toInt())
                val icon = iconTarget?.invoke(task.app) ?: Rect(
                    task.bounds.centerX() - 24, task.bounds.bottom - 120,
                    task.bounds.centerX() + 24, task.bounds.bottom - 72)
                val toHome = destination == Protocol.GESTURE_HOME && p > .65f
                val start = if (toHome) card else task.bounds
                val end = if (toHome) icon else card
                val t = if (toHome) ((p - .65f) / .35f).coerceIn(0f, 1f) else (p / .65f).coerceIn(0f, 1f)
                val width = start.width() + (end.width() - start.width()) * t
                val scale = width / task.bounds.width()
                val x = start.left + (end.left - start.left) * t - task.bounds.left
                val y = start.top + (end.top - start.top) * t - task.bounds.top
                val height = start.height() + (end.height() - start.height()) * t
                tx.setScale(task.leash, scale, scale).setPosition(task.leash, x, y)
                    .setAlpha(task.leash, if (toHome) 1f - t else 1f)
                    .setCrop(task.leash, Rect(0, 0, task.bounds.width(),
                        (height / scale.coerceAtLeast(.01f)).toInt().coerceIn(1, task.bounds.height())))
            }
            tx.apply()
            if (!finishing && ((destination == Protocol.GESTURE_HOME && raw == 1f) ||
                    (destination == Protocol.GESTURE_CANCEL && raw == 0f))) {
                finishing = true
                runCatching { session?.finish(id, destination == Protocol.GESTURE_HOME) }
            }
        } catch (_: RuntimeException) { closeCurrent(true) }
    }
    fun ended(sessionId: Long) { main.post { if (sessionId == id) closeCurrent(false) } }
    private fun closeCurrent(notify: Boolean) {
        if (notify) runCatching { session?.finish(id, false) }
        session = null
        spring?.close(); spring = null
        transaction?.close(); transaction = null
        tasks.forEach { it.leash.release() }; tasks.clear()
        host?.setOnGeometryChanged(null)
        host?.hide()
    }
    override fun close() { main.post { closeCurrent(true) } }
}
