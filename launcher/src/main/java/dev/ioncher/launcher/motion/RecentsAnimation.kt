package dev.ioncher.launcher.motion

import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.SurfaceControl
import dev.ioncher.bridge.IFrameCommit
import dev.ioncher.bridge.IRecentsSession
import dev.ioncher.bridge.NativeMotion
import dev.ioncher.bridge.Protocol
import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/** View geometry is sampled on main; live windows never wait for its rendering/IPC. */
class RecentsAnimation(private val authenticate: () -> Unit) : Closeable {
    interface Host {
        fun show(tasks: List<Bundle>, select: (Int) -> Unit, home: () -> Unit)
        fun cardBounds(taskId: Int): Rect?
        fun progress(value: Float)
        fun hide()
        fun setOnGeometryChanged(callback: (() -> Unit)?)
        fun input(event: android.view.MotionEvent)
        fun returningHome()
    }
    companion object {
        @Volatile var host: Host? = null
        var iconTarget: ((String) -> Rect?)? = null
        var environment: ((Float) -> Unit)? = null
        @Volatile var active = false
    }
    private data class Task(val id: Int, val leash: SurfaceControl, val bounds: Rect, val icon: Rect?)
    private data class Gesture(val progress: Float, val destination: Int, val velocity: Float, val horizontal: Float)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("IoncherRecentsMotion").apply { start() }
    private val animation = Handler(thread.looper)
    private val uiGeneration = AtomicLong()
    @Volatile private var startingId = 0L
    private var generation = 0L
    private var id = 0L
    private var session: IRecentsSession? = null
    private var tasks = emptyList<Task>()
    private var taskIds = IntArray(0)
    private var frameGeometry = FloatArray(0)
    private var frameOutput = FloatArray(0)
    private var frameBounds = emptyArray<RectF>()
    private var frameAlphas = FloatArray(0)
    private var frameRadii = FloatArray(0)
    private var settleAlphas = FloatArray(0)
    private var settleRadii = FloatArray(0)
    private var cards = emptyMap<Int, MotionRect>()
    private val geometry = mutableMapOf<Int, SurfaceTrack>()
    private val settleTargets = mutableMapOf<Int, MotionRect>()
    private var motion: FrameMotion? = null
    private var destination = Protocol.GESTURE_DRAG
    private var renderedProgress = 0f
    private var settlementProgress = 0f
    private var settleDepth = 0f
    private var panelProgress = 0f
    private var panelStart = 0f
    private var selectedTask: Int? = null
    private var endpoint: FrameCompletion? = null
    private val commitTimeout = Runnable { endpoint?.timeout() }
    private var pendingGesture: Gesture? = null
    private var earlyGesture: Pair<Long, Gesture>? = null
    private var horizontal = 0f
    private var gestureQueued = false
    private val choreographer by lazy { Choreographer.getInstance() }
    private val gestureFrame = Choreographer.FrameCallback {
        gestureQueued = false
        val next = pendingGesture
        pendingGesture = null
        if (next != null && session != null && endpoint == null) {
            if (destination == Protocol.GESTURE_DRAG) {
                horizontal = next.horizontal
                frame(next.progress)
            }
            if (next.destination != Protocol.GESTURE_DRAG) settle(next.destination, next.velocity)
        }
    }
    // Only main touches MotionEvent/View state. Progress is coalesced, never a FIFO backlog.
    private var inputDown = 0L
    private var inputTime = 0L
    private val uiLock = Any()
    private var uiFrame: Pair<Long, Float>? = null
    private var uiQueued = false
    private fun publishPanel(value: Float) {
        synchronized(uiLock) {
            uiFrame = generation to value
            if (uiQueued) return
            uiQueued = true
        }
        main.post {
            val latest = synchronized(uiLock) { uiQueued = false; uiFrame.also { uiFrame = null } }
            latest?.takeIf { it.first == uiGeneration.get() }?.let {
                host?.progress(it.second)
                environment?.invoke(it.second)
            }
        }
    }
    fun start(sessionId: Long, input: Array<Bundle>, commands: IRecentsSession) {
        val token = uiGeneration.incrementAndGet()
        startingId = sessionId
        active = true
        main.post {
            if (token != uiGeneration.get()) {
                input.forEach { it.getParcelable("leash", SurfaceControl::class.java)?.release() }
                runCatching { commands.finish(sessionId, false) }
                return@post
            }
            inputDown = 0L
            val ui = host
            val prepared = input.mapNotNull { task ->
                val leash = task.getParcelable("leash", SurfaceControl::class.java) ?: return@mapNotNull null
                val bounds = task.getParcelable("bounds", Rect::class.java)
                if (bounds == null || bounds.isEmpty || !leash.isValid) {
                    leash.release(); return@mapNotNull null
                }
                val icon = task.getParcelable("icon", Rect::class.java) ?: iconTarget?.invoke(task.getString("package").orEmpty())
                Task(task.getInt("taskId"), leash, Rect(bounds), icon?.let(::Rect))
            }
            if (ui == null || prepared.isEmpty()) {
                prepared.forEach { it.leash.release() }
                runCatching { commands.finish(sessionId, false) }
                active = false
                return@post
            }
            ui.setOnGeometryChanged(null)
            ui.hide()
            environment?.invoke(0f)
            ui.show(input.toList(), { selected ->
                animation.post {
                    if (generation == token && tasks.any { it.id == selected }) {
                        selectedTask = selected
                        settle(Protocol.GESTURE_CANCEL)
                    }
                }
            }, { animation.post { if (generation == token) settle(Protocol.GESTURE_HOME) } })
            fun snapshot() = prepared.associate { task ->
                task.id to (ui.cardBounds(task.id) ?: task.bounds).motionRect()
            }
            val initialCards = snapshot()
            animation.post {
                if (token != uiGeneration.get()) {
                    prepared.forEach { it.leash.release() }
                    runCatching { commands.finish(sessionId, false) }
                    return@post
                }
                val early = earlyGesture?.takeIf { it.first == sessionId }?.second
                earlyGesture = null
                closeCurrent(true)
                generation = token
                id = sessionId
                session = commands
                tasks = prepared
                taskIds = IntArray(tasks.size) { tasks[it].id }
                frameGeometry = FloatArray(tasks.size * 12)
                frameOutput = FloatArray(tasks.size * 6 + 2)
                frameBounds = Array(tasks.size) { RectF() }
                frameAlphas = FloatArray(tasks.size)
                frameRadii = FloatArray(tasks.size)
                settleAlphas = FloatArray(tasks.size)
                settleRadii = FloatArray(tasks.size)
                cards = initialCards
                destination = Protocol.GESTURE_DRAG
                renderedProgress = 0f; settlementProgress = 0f; panelProgress = 0f
                settleDepth = 0f; panelStart = 0f
                horizontal = 0f; selectedTask = null
                tasks.forEach { geometry[it.id] = SurfaceTrack(it.bounds.motionRect()) }
                packGeometry(true)
                motion = FrameMotion(::frame)
                active = true
                frame(0f)
                if (early != null) enqueueGesture(early)
            }
            ui.setOnGeometryChanged {
                val updated = snapshot()
                animation.post {
                    if (generation != token || session == null || endpoint != null) return@post
                    val previous = cards
                    cards = updated
                    if (destination == Protocol.GESTURE_DRAG) {
                        packGeometry(true)
                        frame(renderedProgress)
                    } else if (destination == Protocol.GESTURE_RECENTS) {
                        updated.forEach { (task, bounds) -> previous[task]?.let { before ->
                            geometry[task]?.offsetSettlement(bounds.left - before.left, bounds.top - before.top)
                        } }
                        settleTargets.putAll(updated)
                        packGeometry(false)
                        frame(settlementProgress)
                    }
                }
            }
        }
    }
    fun progress(sessionId: Long, value: Float, target: Int, velocity: Float, offsetX: Float) {
        animation.post {
            val next = Gesture(value.coerceIn(0f, 1f), target, velocity, offsetX)
            if (sessionId != id || session == null) {
                if (sessionId == startingId) earlyGesture = sessionId to next
                return@post
            }
            if (endpoint == null) enqueueGesture(next)
        }
    }
    private fun enqueueGesture(next: Gesture) {
        pendingGesture = next
        if (!gestureQueued) { gestureQueued = true; choreographer.postFrameCallback(gestureFrame) }
    }
    private fun settle(target: Int, velocity: Float = 0f) {
        if (target == destination || endpoint != null || session == null) return
        motion?.close()
        frameAlphas.copyInto(settleAlphas)
        frameRadii.copyInto(settleRadii)
        geometry.values.forEach { it.beginSettlement() }
        settleDepth = renderedProgress
        panelStart = panelProgress
        destination = target
        if (target == Protocol.GESTURE_HOME) {
            val token = generation
            main.post { if (token == uiGeneration.get()) host?.returningHome() }
        }
        settleTargets.clear()
        val selected = selectedTask ?: tasks.firstOrNull()?.id
        tasks.forEach { task ->
            settleTargets[task.id] = when (target) {
                Protocol.GESTURE_HOME -> task.icon?.motionRect() ?: run {
                    val w = task.bounds.width() * .16f
                    val h = task.bounds.height() * .16f
                    val x = task.bounds.centerX() + horizontal * task.bounds.height() * .35f
                    MotionRect(x - w / 2, task.bounds.bottom - h, x + w / 2, task.bounds.bottom.toFloat())
                }
                Protocol.GESTURE_CANCEL -> if (task.id == selected) task.bounds.motionRect() else geometry.getValue(task.id).current
                else -> cards.getValue(task.id)
            }
        }
        packGeometry(false)
        val end = if (target == Protocol.GESTURE_CANCEL) 0f else 1f
        val remaining = kotlin.math.abs(end - settleDepth).coerceAtLeast(.15f)
        val duration = if (target == Protocol.GESTURE_HOME) WindowMotionState.CLOSE_MILLIS else 360L
        val speed = ((if (target == Protocol.GESTURE_CANCEL) -velocity else velocity) * duration / 1000f / remaining)
            .coerceIn(0f, 3f)
        // A stopped finger starts at rest; the previous ease-out injected velocity at release.
        motion?.start(duration) {
            if (target == Protocol.GESTURE_HOME) MotionTiming.closeWindow(it) else MotionTiming.settle(it, speed)
        }
    }
    private fun frame(raw: Float) {
        if (endpoint != null || session == null) return
        val p = raw.coerceIn(0f, 1f)
        settlementProgress = p
        try {
            val selectedIndex = taskIds.indexOf(selectedTask ?: taskIds.firstOrNull() ?: -1)
                .coerceAtLeast(0)
            NativeMotion.recentsFrame(frameGeometry, tasks.size, p, destination, selectedIndex,
                horizontal, settleDepth, panelStart, frameOutput)
            renderedProgress = frameOutput[tasks.size * 6].coerceIn(0f, 1f)
            panelProgress = frameOutput[tasks.size * 6 + 1]
            publishPanel(panelProgress)
            for (i in tasks.indices) {
                val task = tasks[i]
                if (!task.leash.isValid) { closeCurrent(true); return }
                val track = geometry.getValue(task.id)
                val o = i * 6
                val left = frameOutput[o]; val top = frameOutput[o + 1]
                val right = frameOutput[o + 2]; val bottom = frameOutput[o + 3]
                track.record(left, top, right, bottom)
                frameBounds[i].set(left, top, right, bottom)
                frameAlphas[i] = if (destination == Protocol.GESTURE_DRAG) frameOutput[o + 4]
                    else settleAlphas[i] + (frameOutput[o + 4] - settleAlphas[i]) * p
                frameRadii[i] = if (destination == Protocol.GESTURE_DRAG) frameOutput[o + 5]
                    else settleRadii[i] + (frameOutput[o + 5] - settleRadii[i]) * p
            }
            val sessionId = id
            val token = generation
            val terminal = raw == 1f && (destination == Protocol.GESTURE_HOME || destination == Protocol.GESTURE_CANCEL)
            val gate = if (terminal) FrameCompletion { timeout ->
                if (generation == token && session != null) {
                    android.util.Log.i("IoncherBridge", "Recents endpoint committed: id=$id, fallback=$timeout")
                    runCatching {
                        selectedTask?.let { session?.launchTask(id, it) }
                            ?: session?.finish(id, destination == Protocol.GESTURE_HOME)
                    }
                }
            }.also { endpoint = it; animation.postDelayed(commitTimeout, 160) } else null
            val ack = gate?.let { gateValue ->
                object : IFrameCommit.Stub() {
                    override fun committed(committedId: Long) {
                        authenticate()
                        if (committedId == sessionId) animation.post {
                            if (generation == token) gateValue.surfaceCommitted()
                        }
                    }
                }
            }
            session?.frame(id, taskIds, frameBounds, frameAlphas, frameRadii,
                renderedProgress, destination, ack)
        } catch (_: RuntimeException) { closeCurrent(true) }
        catch (_: android.os.RemoteException) { closeCurrent(true) }
    }
    private fun packGeometry(dragging: Boolean) {
        tasks.forEachIndexed { index, task ->
            val offset = index * 12
            val source = task.bounds
            frameGeometry[offset] = source.left.toFloat()
            frameGeometry[offset + 1] = source.top.toFloat()
            frameGeometry[offset + 2] = source.right.toFloat()
            frameGeometry[offset + 3] = source.bottom.toFloat()
            val start = if (dragging) geometry.getValue(task.id).current else
                geometry.getValue(task.id).settlementStart
            val end = if (dragging) cards.getValue(task.id) else settleTargets.getValue(task.id)
            frameGeometry[offset + 4] = start.left; frameGeometry[offset + 5] = start.top
            frameGeometry[offset + 6] = start.right; frameGeometry[offset + 7] = start.bottom
            frameGeometry[offset + 8] = end.left; frameGeometry[offset + 9] = end.top
            frameGeometry[offset + 10] = end.right; frameGeometry[offset + 11] = end.bottom
        }
    }
    fun ended(sessionId: Long) { animation.post { if (id == sessionId) closeCurrent(false) } }
    fun overviewInput(sessionId: Long, action: Int, x: Float, y: Float, down: Long, time: Long) {
        val token = uiGeneration.get()
        animation.post {
            if (sessionId != id || session == null ||
                (destination != Protocol.GESTURE_RECENTS && destination != Protocol.GESTURE_HOME)) return@post
            main.post uiInput@ {
                if (token != uiGeneration.get()) return@uiInput
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    if (inputDown != 0L) return@uiInput
                    inputDown = down; inputTime = down
                }
                if (inputDown != down || time < inputTime) return@uiInput
                inputTime = time
                val event = android.view.MotionEvent.obtain(down, time, action, x, y, 0)
                try { host?.input(event) } finally { event.recycle() }
                if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) inputDown = 0L
            }
        }
    }
    private fun closeCurrent(notify: Boolean) {
        val token = generation
        if (notify) runCatching { session?.finish(id, false) }
        session = null
        endpoint?.cancel(); endpoint = null
        animation.removeCallbacks(commitTimeout)
        pendingGesture = null; gestureQueued = false
        choreographer.removeFrameCallback(gestureFrame)
        motion?.close(); motion = null
        tasks.forEach { it.leash.release() }; tasks = emptyList()
        taskIds = IntArray(0); frameGeometry = FloatArray(0); frameOutput = FloatArray(0)
        frameBounds = emptyArray(); frameAlphas = FloatArray(0); frameRadii = FloatArray(0)
        settleAlphas = FloatArray(0); settleRadii = FloatArray(0)
        geometry.clear(); settleTargets.clear(); cards = emptyMap()
        main.post {
            if (token == uiGeneration.get()) {
                inputDown = 0L
                host?.setOnGeometryChanged(null); host?.hide(); environment?.invoke(0f)
                active = false
            }
        }
    }
    override fun close() {
        val token = uiGeneration.incrementAndGet()
        startingId = 0L
        animation.post { earlyGesture = null; closeCurrent(true) }
        main.post {
            if (token == uiGeneration.get()) {
                inputDown = 0L
                host?.setOnGeometryChanged(null); host?.hide(); environment?.invoke(0f)
                active = false
            }
        }
    }
    fun destroy() { close(); animation.post { thread.quitSafely() } }
}
