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
        var environment: ((Float) -> Unit)? = null
        var iconFrame: ((String, Rect?, Float) -> Unit)? = null
        @Volatile var active = false
    }
    private data class Task(val id: Int, val app: String, val leash: SurfaceControl,
                            val bounds: Rect)
    private val main = Handler(Looper.getMainLooper())
    private var id = 0L
    private var session: IRecentsSession? = null
    private val tasks = mutableListOf<Task>()
    private var motion: FrameMotion? = null
    private var transaction: SurfaceControl.Transaction? = null
    private var destination = Protocol.GESTURE_DRAG
    private var renderedProgress = 0f
    private var settlementProgress = 0f
    private var settlementStart = 0f
    private val geometry = mutableMapOf<Int, SurfaceTrack>()
    private val homeTargets = mutableMapOf<Int, Rect>()
    private var settleDepth = 0f
    private var panelProgress = 0f
    private var panelStart = 0f
    private var selectedTask: Int? = null
    private var finishing = false
    private var inputDown = 0L
    private var inputTime = 0L
    private val choreographer = Choreographer.getInstance()
    private data class Gesture(val progress: Float, val destination: Int, val velocity: Float, val horizontal: Float)
    private var pendingGesture: Gesture? = null
    private var horizontal = 0f
    private var gestureFrameQueued = false
    private val gestureFrame = Choreographer.FrameCallback {
        gestureFrameQueued = false
        val next = pendingGesture
        pendingGesture = null
        if (next != null && session != null) {
            if (destination == Protocol.GESTURE_DRAG) {
                horizontal = next.horizontal
                // Present the final drag sample before starting settlement; terminal samples
                // can replace the last MOVE in the same Choreographer frame.
                frame(next.progress)
            }
            if (next.destination != Protocol.GESTURE_DRAG) settle(next.destination, next.velocity)
        }
    }
    fun start(sessionId: Long, input: Array<Bundle>, commands: IRecentsSession) {
        main.post {
            closeCurrent(true)
            id = sessionId
            session = commands
            active = true
            destination = Protocol.GESTURE_DRAG
            renderedProgress = 0f
            settlementProgress = 0f
            finishing = false
            horizontal = 0f
            selectedTask = null
            for (task in input) {
                val leash = task.getParcelable("leash", SurfaceControl::class.java) ?: continue
                val bounds = task.getParcelable("bounds", Rect::class.java)
                if (bounds == null) { leash.release(); continue }
                if (!leash.isValid || bounds.isEmpty) { leash.release(); continue }
                tasks += Task(task.getInt("taskId"), task.getString("package").orEmpty(), leash, Rect(bounds))
            }
            val ui = host
            if (ui == null || tasks.isEmpty()) { closeCurrent(true); return@post }
            // Capture destinations before scaling/blurring the workspace. Re-measuring icons
            // inside frame() would move the destination along with the animated desktop.
            tasks.forEach { task ->
                input.firstOrNull { it.getInt("taskId") == task.id }
                    ?.getParcelable("icon", Rect::class.java)?.let { homeTargets[task.id] = Rect(it) }
                    ?: iconTarget?.invoke(task.app)?.let { homeTargets[task.id] = Rect(it) }
            }
            ui.show(input.toList(), { selected ->
                // Animate the live selected window back to fullscreen before Shell commits focus.
                if (tasks.any { it.id == selected }) {
                    selectedTask = selected
                    settle(Protocol.GESTURE_CANCEL)
                }
            }, {
                settle(Protocol.GESTURE_HOME)
            })
            for (task in tasks) geometry[task.id] = SurfaceTrack(task.bounds.motionRect())
            ui.setOnGeometryChanged {
                if (session != null) frame(if (destination == Protocol.GESTURE_DRAG)
                    renderedProgress else settlementProgress)
            }
            transaction = SurfaceControl.Transaction()
            motion = FrameMotion(::frame)
            frame(0f)
        }
    }
    fun progress(sessionId: Long, value: Float, target: Int, velocity: Float, offsetX: Float) {
        main.post {
            if (sessionId != id || session == null) return@post
            pendingGesture = Gesture(value.coerceIn(0f, 1f), target, velocity, offsetX)
            if (!gestureFrameQueued) {
                gestureFrameQueued = true
                choreographer.postFrameCallback(gestureFrame)
            }
        }
    }
    private fun settle(target: Int, velocity: Float = 0f) {
        if (target == destination) return
        // Freeze the actual displayed geometry before changing the trajectory.
        // Reinterpreting drag progress as home progress jumps at finger-up.
        geometry.values.forEach { it.beginSettlement() }
        settlementStart = renderedProgress
        settleDepth = renderedProgress
        panelStart = panelProgress
        destination = target
        val endProgress = if (target == Protocol.GESTURE_CANCEL) 0f else 1f
        val remaining = kotlin.math.abs(endProgress - settlementStart).coerceAtLeast(.15f)
        val directedVelocity = if (target == Protocol.GESTURE_CANCEL) -velocity else velocity
        val duration = if (target == Protocol.GESTURE_HOME) 380L else 340L
        val speed = (directedVelocity * duration / 1000f / remaining).coerceIn(0f, 3f)
        motion?.start(duration) { time ->
            // At rest use a strong ease-out; moving releases preserve their initial speed.
            if (speed > .05f) MotionTiming.settle(time, speed) else MotionTiming.emphasized(time)
        }
    }
    private fun frame(raw: Float) {
        val p = raw.coerceIn(0f, 1f)
        settlementProgress = p
        val dragging = destination == Protocol.GESTURE_DRAG
        val overviewEnd = if (destination == Protocol.GESTURE_RECENTS) 1f else 0f
        renderedProgress = if (dragging) p else settleDepth + (overviewEnd - settleDepth) * p
        val ui = host ?: run { closeCurrent(true); return }
        panelProgress = if (dragging) p else panelStart +
            ((if (destination == Protocol.GESTURE_RECENTS) 1f else 0f) - panelStart) * p
        ui.progress(panelProgress)
        environment?.invoke(renderedProgress.coerceIn(0f, 1f))
        val tx = transaction ?: return
        try {
            var cornerRadius = 0f
            for (task in tasks) {
                if (!task.leash.isValid) continue
                val card = ui.cardBounds(task.id) ?: task.bounds
                val icon = homeTargets[task.id]
                // An app absent from the visible workspace has no icon destination. Keep the
                // window's aspect ratio and close toward the gesture origin instead of a fake icon.
                val fallbackWidth = task.bounds.width() * .16f
                val fallbackHeight = task.bounds.height() * .16f
                val centerX = task.bounds.centerX() + horizontal * task.bounds.height() * .35f
                val bottom = task.bounds.bottom.toFloat()
                val home = icon?.motionRect() ?: MotionRect(centerX - fallbackWidth / 2,
                    bottom - fallbackHeight, centerX + fallbackWidth / 2, bottom)
                val track = geometry[task.id] ?: continue
                val frame = if (dragging) track.dragFollowing(card.motionRect(), p, horizontal) else {
                    val end = when (destination) {
                        Protocol.GESTURE_HOME -> home
                        Protocol.GESTURE_CANCEL -> task.bounds.motionRect()
                        else -> card.motionRect()
                    }
                    track.settle(end, p, false)
                }
                val pose = SurfaceGeometry.fit(task.bounds.width().toFloat(), task.bounds.height().toFloat(), frame)
                val visualRadius = if (destination == Protocol.GESTURE_HOME)
                    minOf(frame.width, frame.height) * (.045f + .175f * p) else
                    minOf(frame.width, frame.height) * .045f * renderedProgress.coerceIn(0f, 1f)
                cornerRadius = maxOf(cornerRadius, visualRadius / pose.scale)
                tx.setScale(task.leash, pose.scale, pose.scale)
                    .setPosition(task.leash, pose.x - task.bounds.left, pose.y - task.bounds.top)
                    .setAlpha(task.leash, if (destination == Protocol.GESTURE_HOME)
                        1f - MotionTiming.reveal(p, .72f, 1f) else 1f)
                    .setCrop(task.leash, pose.cropRect())
                if (destination == Protocol.GESTURE_HOME && icon != null)
                    iconFrame?.invoke(task.app, Rect(frame.left.toInt(), frame.top.toInt(),
                        frame.right.toInt(), frame.bottom.toInt()), MotionTiming.reveal(p, .62f, .96f))
            }
            tx.apply()
            session?.frame(id, renderedProgress.coerceIn(0f, 1f), cornerRadius.coerceIn(0f, 4096f))
            if (!finishing && raw == 1f &&
                (destination == Protocol.GESTURE_HOME || destination == Protocol.GESTURE_CANCEL)) {
                finishing = true
                runCatching {
                    val selected = selectedTask
                    if (selected != null && selected != tasks.firstOrNull()?.id)
                        session?.launchTask(id, selected)
                    else session?.finish(id, destination == Protocol.GESTURE_HOME)
                }
            }
        } catch (_: RuntimeException) { closeCurrent(true) }
        catch (_: android.os.RemoteException) { closeCurrent(true) }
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
        motion?.close(); motion = null
        transaction?.close(); transaction = null
        tasks.forEach { iconFrame?.invoke(it.app, null, 0f); it.leash.release() }; tasks.clear()
        geometry.clear()
        homeTargets.clear()
        host?.setOnGeometryChanged(null)
        host?.hide()
        environment?.invoke(0f)
        active = false
    }
    override fun close() { main.post { closeCurrent(true) } }
}
