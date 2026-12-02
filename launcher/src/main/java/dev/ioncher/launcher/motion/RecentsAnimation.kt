package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceControl
import android.view.Choreographer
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
        fun input(event: android.view.MotionEvent)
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
    private var settlementProgress = 0f
    private var settlementStart = 0f
    private val geometry = mutableMapOf<Int, SurfaceTrack>()
    private var finishing = false
    private var inputDown = 0L
    private var inputTime = 0L
    private val choreographer = Choreographer.getInstance()
    private var pendingGesture: Pair<Float, Int>? = null
    private var gestureFrameQueued = false
    private val gestureFrame = Choreographer.FrameCallback {
        gestureFrameQueued = false
        val next = pendingGesture
        pendingGesture = null
        if (next != null && session != null) {
            if (next.second == Protocol.GESTURE_DRAG) {
                destination = Protocol.GESTURE_DRAG
                spring?.snap(next.first)
            } else settle(next.second)
        }
    }
    fun start(sessionId: Long, input: Array<Bundle>, commands: IRecentsSession) {
        main.post {
            closeCurrent(true)
            id = sessionId
            session = commands
            destination = Protocol.GESTURE_DRAG
            renderedProgress = 0f
            settlementProgress = 0f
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
                settle(Protocol.GESTURE_HOME)
            })
            for (task in tasks) geometry[task.id] = SurfaceTrack(task.bounds.motionRect())
            ui.setOnGeometryChanged {
                if (session != null) frame(if (destination == Protocol.GESTURE_DRAG)
                    renderedProgress else settlementProgress)
            }
            transaction = SurfaceControl.Transaction()
            spring = NativeSpring(::frame)
            spring?.snap(0f)
        }
    }
    fun progress(sessionId: Long, value: Float, target: Int) {
        main.post {
            if (sessionId != id || session == null) return@post
            pendingGesture = value.coerceIn(0f, 1f) to target
            if (!gestureFrameQueued) {
                gestureFrameQueued = true
                choreographer.postFrameCallback(gestureFrame)
            }
        }
    }
    private fun settle(target: Int) {
        if (target == destination) return
        // Freeze the actual displayed geometry before changing the trajectory.
        // Reinterpreting drag progress as home progress jumps at finger-up.
        geometry.values.forEach { it.beginSettlement() }
        settlementStart = renderedProgress
        destination = target
        spring?.snap(0f)
        spring?.animateTo(1f)
    }
    private fun frame(raw: Float) {
        val p = raw.coerceIn(0f, 1f)
        settlementProgress = p
        val dragging = destination == Protocol.GESTURE_DRAG
        val overviewEnd = if (destination == Protocol.GESTURE_RECENTS) .65f else 0f
        renderedProgress = if (dragging) p else settlementStart + (overviewEnd - settlementStart) * p
        val ui = host ?: run { closeCurrent(true); return }
        ui.progress(renderedProgress)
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
                val track = geometry[task.id] ?: continue
                val frame = if (dragging) track.drag(card.motionRect(), p / .65f) else {
                    val end = when (destination) {
                        Protocol.GESTURE_HOME -> icon
                        Protocol.GESTURE_CANCEL -> task.bounds
                        else -> card
                    }
                    track.settle(end.motionRect(), p, destination == Protocol.GESTURE_HOME)
                }
                val pose = SurfaceGeometry.fit(task.bounds.width().toFloat(), task.bounds.height().toFloat(), frame)
                tx.setScale(task.leash, pose.scale, pose.scale)
                    .setPosition(task.leash, pose.x - task.bounds.left, pose.y - task.bounds.top)
                    .setAlpha(task.leash, if (destination == Protocol.GESTURE_HOME)
                        1f - ((p - .85f) / .15f).coerceIn(0f, 1f) else 1f)
                    .setCrop(task.leash, pose.cropRect())
            }
            tx.apply()
            if (!finishing && raw == 1f &&
                (destination == Protocol.GESTURE_HOME || destination == Protocol.GESTURE_CANCEL)) {
                finishing = true
                runCatching { session?.finish(id, destination == Protocol.GESTURE_HOME) }
            }
        } catch (_: RuntimeException) { closeCurrent(true) }
    }
    fun ended(sessionId: Long) { main.post { if (sessionId == id) closeCurrent(false) } }
    fun overviewInput(sessionId: Long, action: Int, x: Float, y: Float, down: Long, time: Long) {
        main.post {
            if (sessionId != id || session == null || destination != Protocol.GESTURE_RECENTS) return@post
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                if (inputDown != 0L) return@post
                inputDown = down
                inputTime = down
            }
            if (inputDown != down || time < inputTime) return@post
            inputTime = time
            val event = android.view.MotionEvent.obtain(down, time, action, x, y, 0)
            try { host?.input(event) } finally { event.recycle() }
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
                inputDown = 0L
        }
    }
    private fun closeCurrent(notify: Boolean) {
        if (notify) runCatching { session?.finish(id, false) }
        session = null
        inputDown = 0L
        pendingGesture = null
        gestureFrameQueued = false
        choreographer.removeFrameCallback(gestureFrame)
        spring?.close(); spring = null
        transaction?.close(); transaction = null
        tasks.forEach { it.leash.release() }; tasks.clear()
        geometry.clear()
        host?.setOnGeometryChanged(null)
        host?.hide()
    }
    override fun close() { main.post { closeCurrent(true) } }
}
