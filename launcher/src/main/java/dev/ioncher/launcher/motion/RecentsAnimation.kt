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
import dev.ioncher.bridge.IHistorySession
import dev.ioncher.bridge.ITaskThumbnail
import dev.ioncher.bridge.ThumbnailSpec
import dev.ioncher.bridge.NativeMotion
import dev.ioncher.bridge.Protocol
import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/** Main samples card geometry; only the final live-to-preview handoff waits for a draw. */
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
    interface PreviewHost : Host {
        fun cardRadius(taskId: Int): Float?
        fun showLivePreviews()
        fun hideLivePreviews()
        fun previewFrameSubmitted(submitted: (Boolean) -> Unit)
    }
    interface OverviewBackdrop {
        fun prepare(): Boolean
        fun progress(value: Float)
        fun hide()
    }
    companion object {
        @Volatile var host: Host? = null
        var overviewBackdrop: OverviewBackdrop? = null // Main only.
        var homeTileTap: ((String, Float, Float) -> Unit)? = null
        var iconTarget: ((String) -> Rect?)? = null
        var environment: ((Float) -> Unit)? = null
        @Volatile var active = false
    }
    private data class Task(val id: Int, val leash: SurfaceControl, val bounds: Rect, val icon: Rect?, val inherited: GestureMotionState?)
    private data class Gesture(val progress: Float, val destination: Int, val velocity: Float, val horizontal: Float)
    private data class Takeover(val sessionId: Long, val poses: Array<Bundle>, val gesture: Gesture)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("IoncherRecentsMotion").apply { start() }
    private val animation = Handler(thread.looper)
    private val uiGeneration = AtomicLong()
    @Volatile private var startingId = 0L
    private var shellDriven = false
    private var joinedWindows = false
    private var catalogueId = 0L // main looper only
    private var catalogue = emptyList<Bundle>()
    private val thumbnailsRequested = mutableSetOf<Int>()
    private var earlyTakeover: Takeover? = null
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
    private var previousSamples = emptyArray<DoubleArray>()
    private var velocities = emptyArray<DoubleArray>()
    private var sampleTime = 0L
    private var closing = emptyList<GestureMotionState>()
    private data class CardTarget(val bounds: MotionRect, val radius: Float?)
    private var cards = emptyMap<Int, CardTarget>()
    private val geometry = mutableMapOf<Int, SurfaceTrack>()
    private val settleTargets = mutableMapOf<Int, MotionRect>()
    private var motion: FrameMotion? = null
    private var destination = Protocol.GESTURE_DRAG
    private var renderedProgress = 0f
    private var dragProgress = 0f
    private var settlementProgress = 0f
    private var settleDepth = 0f
    private var panelProgress = 0f
    private var panelStart = 0f
    private var selectedTask: Int? = null
    private var endpoint: FrameCompletion? = null
    private var overviewEndpoint: FrameCompletion? = null
    private var overviewHandoff: FrameMotion? = null
    private var overviewBlend = 0f
    private var previewRequested = false
    private var overviewGeometryStart = 0f
    @Volatile private var overviewCycle = 0L
    private var catalogueReady = false // Motion looper only.
    private val overviewCommitTimeout = Runnable { overviewEndpoint?.timeout() }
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
            if (shellDriven) {
                // Shell owns the surfaces, but input routing must observe the same state.
                destination = next.destination
                if (next.destination == Protocol.GESTURE_DRAG) {
                    horizontal = next.horizontal
                    frame(next.progress)
                }
            } else if (destination == Protocol.GESTURE_DRAG) {
                horizontal = next.horizontal
                frame(next.progress)
            }
            if (next.destination != Protocol.GESTURE_DRAG && !shellDriven) settle(next.destination, next.velocity)
            else if (shellDriven && next.destination == Protocol.GESTURE_HOME) {
                val token = generation
                main.post { if (token == uiGeneration.get()) host?.returningHome() }
            }
        }
    }
    // Only main touches MotionEvent/View state. Progress is coalesced, never a FIFO backlog.
    private var inputDown = 0L
    private var inputTime = 0L
    private val uiLock = Any()
    private data class UiFrame(val generation: Long, val panel: Float, val depth: Float)
    private var uiFrame: UiFrame? = null
    private var uiQueued = false
    private fun publishPanel(value: Float) {
        synchronized(uiLock) {
            uiFrame = UiFrame(generation, value, renderedProgress)
            if (uiQueued) return
            uiQueued = true
        }
        main.post {
            val latest = synchronized(uiLock) { uiQueued = false; uiFrame.also { uiFrame = null } }
            latest?.takeIf { it.generation == uiGeneration.get() }?.let {
                host?.progress(it.panel)
                environment?.invoke(it.depth)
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
            if (catalogueId != sessionId && !HistoryAnimation.active) overviewBackdrop?.hide()
            catalogueId = sessionId
            catalogue = emptyList() // Never retain live surface handles as catalogue metadata.
            thumbnailsRequested.clear()
            val ui = host
            val prepared = input.mapNotNull { task ->
                val leash = task.getParcelable("leash", SurfaceControl::class.java) ?: return@mapNotNull null
                val bounds = task.getParcelable("bounds", Rect::class.java)
                if (bounds == null || bounds.isEmpty || !leash.isValid) {
                    leash.release(); return@mapNotNull null
                }
                val icon = task.getParcelable("icon", Rect::class.java) ?: iconTarget?.invoke(task.getString("package").orEmpty())
                Task(task.getInt("taskId"), leash, Rect(bounds), icon?.let(::Rect),
                    task.getDoubleArray("motion")?.let(::GestureMotionState))
            }
            if (ui == null || prepared.isEmpty()) {
                prepared.forEach { it.leash.release() }
                runCatching { commands.finish(sessionId, false) }
                active = false
                return@post
            }
            ui.setOnGeometryChanged(null)
            ui.hide()
            environment?.invoke(prepared.firstOrNull()?.inherited?.initial?.get(10)?.toFloat() ?: 0f)
            ui.show(input.toList(), { selected ->
                animation.post {
                    if (generation == token && tasks.any { it.id == selected }) {
                        selectedTask = selected
                        settle(Protocol.GESTURE_CANCEL)
                    }
                }
            }, { animation.post { if (generation == token) settle(Protocol.GESTURE_HOME) } })
            fun snapshot() = prepared.associate { task ->
                task.id to CardTarget((ui.cardBounds(task.id) ?: task.bounds).motionRect(),
                    (ui as? PreviewHost)?.cardRadius(task.id))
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
                closeCurrent(id != sessionId)
                generation = token
                id = sessionId
                session = commands
                shellDriven = input.all { it.getBoolean("shellMotion", false) }
                joinedWindows = false
                tasks = prepared
                taskIds = IntArray(tasks.size) { tasks[it].id }
                frameGeometry = FloatArray(tasks.size * 12)
                frameOutput = FloatArray(tasks.size * 6 + 2)
                frameBounds = Array(tasks.size) { RectF() }
                frameAlphas = FloatArray(tasks.size)
                frameRadii = FloatArray(tasks.size)
                settleAlphas = FloatArray(tasks.size)
                settleRadii = FloatArray(tasks.size)
                previousSamples = Array(tasks.size) { DoubleArray(7) }
                velocities = Array(tasks.size) { i ->
                    DoubleArray(7) { channel -> tasks[i].inherited?.initial?.get(channel * 2 + 1) ?: 0.0 }
                }
                sampleTime = 0L
                closing = emptyList()
                cards = initialCards
                destination = Protocol.GESTURE_DRAG
                renderedProgress = 0f; dragProgress = 0f; settlementProgress = 0f; panelProgress = 0f
                settleDepth = 0f; panelStart = 0f
                horizontal = 0f; selectedTask = null
                tasks.forEach { geometry[it.id] = SurfaceTrack(it.bounds.motionRect()) }
                packGeometry(true)
                motion = FrameMotion(::frame)
                active = true
                frame(0f)
                if (early != null) enqueueGesture(early)
                val takeover = earlyTakeover
                earlyTakeover = null
                if (takeover?.sessionId == sessionId) adopt(takeover)
            }
            ui.setOnGeometryChanged {
                val updated = snapshot()
                animation.post {
                    if (generation != token || session == null || endpoint != null) return@post
                    val previous = cards
                    cards = updated
                    if (destination == Protocol.GESTURE_DRAG) {
                        packGeometry(true)
                        frame(dragProgress)
                    } else if (destination == Protocol.GESTURE_RECENTS && updated != previous && overviewEndpoint == null) {
                        // A late layout/pager update may change the destination, not the
                        // already visible window. Rebase the remaining travel at this pose.
                        if (settlementProgress < 1f) {
                            overviewGeometryStart = settlementProgress
                            geometry.values.forEach { it.beginSettlement() }
                            frameRadii.copyInto(settleRadii)
                        }
                        updated.forEach { (task, card) -> settleTargets[task] = card.bounds }
                        packGeometry(false)
                        frame(settlementProgress)
                    }
                }
            }
        }
    }
    fun catalogue(sessionId: Long, input: Array<Bundle>, commands: IHistorySession) {
        main.post {
            if (sessionId != startingId || sessionId != catalogueId) return@post
            val ui = host as? HistoryAnimation.Host ?: return@post
            val token = uiGeneration.get()
            catalogue = input.toList()
            ui.showHistory(catalogue, { selected ->
                val card = ui.cardBounds(selected)?.let(::Rect)
                val radius = (ui as? PreviewHost)?.cardRadius(selected) ?: 0f
                animation.post {
                    if (generation != token || session == null || endpoint != null) return@post
                    if (tasks.any { it.id == selected }) {
                        selectedTask = selected
                        settle(Protocol.GESTURE_CANCEL)
                    } else if (card != null) runCatching { commands.launchTask(sessionId, selected, card, radius) }
                }
            }, { task -> runCatching { commands.dismissTask(sessionId, task) } }, {
                animation.post { if (generation == token) settle(Protocol.GESTURE_HOME) }
            }, { visible ->
                visible.take(3).filter { thumbnailsRequested.add(it) }.forEach { task ->
                    val callback = object : ITaskThumbnail.Stub() {
                        override fun thumbnail(id: Long, taskId: Int, image: android.graphics.Bitmap?) {
                            authenticate()
                            require(id == sessionId && taskId == task)
                            require(image == null || (!image.isRecycled && !image.isMutable &&
                                image.config == android.graphics.Bitmap.Config.ARGB_8888 &&
                                ThumbnailSpec.dimensions(image.width, image.height) &&
                                image.allocationByteCount <= ThumbnailSpec.MAX_BYTES))
                            main.post {
                                if (token == uiGeneration.get() && id == catalogueId)
                                    ui.thumbnail(taskId, image)
                            }
                        }
                    }
                    runCatching { commands.requestThumbnail(sessionId, task, callback) }
                }
            })
            // Rebuilding metadata must not flash a fully transparent panel during a drag.
            animation.post {
                if (generation == token) {
                    catalogueReady = true
                    if (destination == Protocol.GESTURE_RECENTS) frame(settlementProgress)
                    else publishPanel(panelProgress)
                }
            }
            animation.post {
                if (generation == token && destination == Protocol.GESTURE_HOME)
                    main.post { if (token == uiGeneration.get()) ui.returningHome() }
            }
        }
    }
    fun removed(sessionId: Long, task: Int) {
        main.post {
            if (sessionId != catalogueId || sessionId != startingId) return@post
            catalogue = catalogue.filter { it.getInt("taskId") != task }
            (host as? HistoryAnimation.Host)?.removeTask(task)
        }
    }
    fun depth(sessionId: Long, value: Float, joined: Boolean) {
        animation.post {
            if (sessionId != id || session == null || !shellDriven) return@post
            renderedProgress = value
            joinedWindows = joined
            if (joined) {
                panelProgress = 0f
            } else if (destination == Protocol.GESTURE_HOME) panelProgress = value
            publishPanel(panelProgress)
            if (joined || destination == Protocol.GESTURE_HOME) {
                val token = generation
                main.post { if (token == uiGeneration.get()) host?.returningHome() }
            }
        }
    }
    fun progress(sessionId: Long, value: Float, target: Int, velocity: Float, offsetX: Float) {
        animation.post {
            val next = Gesture(value.coerceIn(0f, 1f), target, velocity, offsetX)
            if (sessionId != id || session == null || generation != uiGeneration.get()) {
                if (sessionId == startingId) earlyGesture = sessionId to next
                return@post
            }
            if (endpoint == null) enqueueGesture(next)
        }
    }
    fun takeover(sessionId: Long, poses: Array<Bundle>, progress: Float, target: Int,
                 velocity: Float, offsetX: Float) {
        animation.post {
            val next = Takeover(sessionId, poses, Gesture(progress, target, velocity, offsetX))
            if (sessionId == id && session != null && generation == uiGeneration.get()) adopt(next)
            else if (sessionId == startingId) earlyTakeover = next
        }
    }
    private fun adopt(next: Takeover) {
        if (next.sessionId != id || session == null || !shellDriven) return
        val poses = next.poses
        if (poses.map { it.getInt("taskId") }.toSet() != tasks.map { it.id }.toSet()) {
            closeCurrent(true)
            return
        }
        pendingGesture = null
        choreographer.removeFrameCallback(gestureFrame); gestureQueued = false
        tasks.forEachIndexed { i, task ->
            val pose = poses.first { it.getInt("taskId") == task.id }.getDoubleArray("motion")!!
            geometry.getValue(task.id).record(pose[0].toFloat(), pose[2].toFloat(), pose[4].toFloat(), pose[6].toFloat())
            frameBounds[i].set(pose[0].toFloat(), pose[2].toFloat(), pose[4].toFloat(), pose[6].toFloat())
            frameAlphas[i] = pose[8].toFloat(); frameRadii[i] = pose[12].toFloat()
            for (channel in 0..6) velocities[i][channel] = pose[channel * 2 + 1]
        }
        sampleTime = 0L
        renderedProgress = poses[0].getDoubleArray("motion")!![10].toFloat()
        horizontal = next.gesture.horizontal; shellDriven = false
        destination = Protocol.GESTURE_DRAG
        settle(next.gesture.destination, next.gesture.velocity)
    }
    private fun enqueueGesture(next: Gesture) {
        pendingGesture = next
        if (!gestureQueued) { gestureQueued = true; choreographer.postFrameCallback(gestureFrame) }
    }
    private fun settle(target: Int, velocity: Float = 0f) {
        if (target == destination || endpoint != null || overviewEndpoint != null || session == null || shellDriven) return
        motion?.close()
        val leavingOverview = destination == Protocol.GESTURE_RECENTS
        val restoringLiveAlpha = leavingOverview && overviewBlend > 0f
        clearOverviewHandoff()
        if (leavingOverview) {
            val token = generation
            val cycle = overviewCycle
            main.post {
                if (token == uiGeneration.get() && cycle == overviewCycle) {
                    (host as? PreviewHost)?.hideLivePreviews()
                    overviewBackdrop?.hide()
                }
            }
        }
        // The still-owned app can resume from the overview, not from a faded snapshot.
        if (restoringLiveAlpha) frameAlphas.fill(1f)
        overviewGeometryStart = 0f
        frameAlphas.copyInto(settleAlphas)
        frameRadii.copyInto(settleRadii)
        geometry.values.forEach { it.beginSettlement() }
        settleDepth = renderedProgress
        panelStart = panelProgress
        destination = target
        if (target == Protocol.GESTURE_HOME) {
            val token = generation
            main.post { if (token == uiGeneration.get()) host?.returningHome() }
        } else if (target == Protocol.GESTURE_RECENTS) {
            val token = generation
            val cycle = overviewCycle
            // Lay out the final window while the app is traveling; it cannot take input yet.
            main.post {
                if (token == uiGeneration.get() && cycle == overviewCycle && overviewBackdrop?.prepare() == false)
                    onOverviewPreviewDrawn(token, cycle, false)
            }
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
                else -> cards.getValue(task.id).bounds
            }
        }
        packGeometry(false)
        val end = if (target == Protocol.GESTURE_CANCEL) 0f else 1f
        val remaining = kotlin.math.abs(end - settleDepth).coerceAtLeast(.15f)
        var duration = when (target) {
            Protocol.GESTURE_HOME -> WindowMotionState.CLOSE_MILLIS
            Protocol.GESTURE_RECENTS -> 240L
            else -> 280L
        }
        val speed = ((if (target == Protocol.GESTURE_CANCEL) -velocity else velocity) * duration / 1000f / remaining)
            .coerceIn(0f, 3f)
        if (target == Protocol.GESTURE_HOME) {
            closing = tasks.mapIndexed { i, task ->
                val b = frameBounds[i]
                val snapshot = doubleArrayOf(b.left.toDouble(), 0.0, b.top.toDouble(), 0.0,
                    b.right.toDouble(), 0.0, b.bottom.toDouble(), 0.0,
                    frameAlphas[i].toDouble(), 0.0, settleDepth.toDouble(), 0.0,
                    frameRadii[i].toDouble(), 0.0)
                GestureMotionState(snapshot).also {
                    it.beginClose(MotionRect(b.left, b.top, b.right, b.bottom), frameAlphas[i], settleDepth,
                        frameRadii[i], velocities[i], settleTargets.getValue(task.id))
                }
            }
            duration = closing.maxOf { it.durationMillis }
        }
        // A stopped finger starts at rest; the previous ease-out injected velocity at release.
        motion?.start(duration) {
            if (target == Protocol.GESTURE_HOME) it else MotionTiming.settle(it, speed)
        }
    }
    private fun frame(raw: Float) {
        if (endpoint != null || overviewEndpoint != null || session == null || generation != uiGeneration.get()) return
        val p = raw.coerceIn(0f, 1f)
        if (destination == Protocol.GESTURE_DRAG) dragProgress = p
        settlementProgress = p
        try {
            val selectedIndex = taskIds.indexOf(selectedTask ?: taskIds.firstOrNull() ?: -1)
                .coerceAtLeast(0)
            val overview = destination == Protocol.GESTURE_RECENTS
            val geometryProgress = if (overview && overviewGeometryStart > 0f)
                ((p - overviewGeometryStart) / (1f - overviewGeometryStart)).coerceIn(0f, 1f) else p
            NativeMotion.recentsFrame(frameGeometry, tasks.size, geometryProgress, destination, selectedIndex,
                horizontal, settleDepth, panelStart, frameOutput)
            renderedProgress = if (overview) settleDepth + (1f - settleDepth) * p
                else frameOutput[tasks.size * 6].coerceIn(0f, 1f)
            panelProgress = if (overview) panelStart + (1f - panelStart) * p else frameOutput[tasks.size * 6 + 1]
            val inheritedDepth = tasks.firstOrNull()?.inherited?.initial?.get(10)?.toFloat()
            if (destination == Protocol.GESTURE_DRAG && inheritedDepth != null)
                renderedProgress = inheritedDepth + (1f - inheritedDepth) * p
            val now = System.nanoTime()
            val dt = (now - sampleTime) / 1e9
            for (i in tasks.indices) {
                val task = tasks[i]
                if (!task.leash.isValid) { closeCurrent(true); return }
                val track = geometry.getValue(task.id)
                val o = i * 6
                var bounds = MotionRect(frameOutput[o], frameOutput[o + 1], frameOutput[o + 2], frameOutput[o + 3])
                var alpha = if (destination == Protocol.GESTURE_DRAG) frameOutput[o + 4]
                    else settleAlphas[i] + (frameOutput[o + 4] - settleAlphas[i]) * p
                var radius = if (destination == Protocol.GESTURE_DRAG) frameOutput[o + 5]
                    else settleRadii[i] + (frameOutput[o + 5] - settleRadii[i]) * p
                if (destination == Protocol.GESTURE_DRAG) task.inherited?.let {
                    bounds = it.drag(task.bounds.motionRect(), bounds, p)
                    alpha = it.initial[8].toFloat() + (alpha - it.initial[8].toFloat()) * p
                    radius = it.initial[12].toFloat() + (radius - it.initial[12].toFloat()) * p
                }
                if (destination == Protocol.GESTURE_HOME && closing.size == tasks.size) {
                    val sample = closing[i].close(p * closing.maxOf { it.durationMillis } / 1000.0)
                    bounds = MotionRect(sample[0].toFloat(), sample[3].toFloat(), sample[6].toFloat(), sample[9].toFloat())
                    // Same size-driven app/icon blend as Shell; no second temporal fade.
                    alpha = sample[12].toFloat()
                    renderedProgress = sample[15].toFloat().coerceIn(0f, 1f)
                    radius = sample[18].toFloat().coerceIn(0f, 4096f)
                }
                if (overview) {
                    cards[task.id]?.radius?.let { radius = settleRadii[i] + (it - settleRadii[i]) * geometryProgress }
                    // Behind this perfectly aligned pose a prepared snapshot (or placeholder)
                    // can take over. Never draw it through a moving app.
                    alpha *= 1f - overviewBlend
                }
                track.record(bounds)
                frameBounds[i].set(bounds.left, bounds.top, bounds.right, bounds.bottom)
                frameAlphas[i] = alpha.coerceIn(0f, 1f)
                frameRadii[i] = radius
                val values = doubleArrayOf(bounds.left.toDouble(), bounds.top.toDouble(), bounds.right.toDouble(),
                    bounds.bottom.toDouble(), frameAlphas[i].toDouble(), renderedProgress.toDouble(), radius.toDouble())
                if (sampleTime != 0L && dt >= .001 && dt <= .1 &&
                    !(destination == Protocol.GESTURE_DRAG && p == 0f && task.inherited != null)) for (channel in values.indices)
                    velocities[i][channel] = ((values[channel] - previousSamples[i][channel]) / dt).coerceIn(-100000.0, 100000.0)
                values.copyInto(previousSamples[i])
            }
            sampleTime = now
            publishPanel(panelProgress)
            val sessionId = id
            val token = generation
            val terminal = !shellDriven && raw == 1f && (destination == Protocol.GESTURE_HOME || destination == Protocol.GESTURE_CANCEL)
            val gate = if (terminal) FrameCompletion { timeout ->
                if (generation == token && session != null) {
                    android.util.Log.i("IoncherBridge", "Recents endpoint committed: id=$id, fallback=$timeout")
                    runCatching {
                        selectedTask?.let { session?.launchTask(id, it) }
                            ?: session?.finish(id, destination == Protocol.GESTURE_HOME)
                    }
                }
            }.also { endpoint = it; animation.postDelayed(commitTimeout, 160) } else null
            val overviewGate = if (overview && overviewBlend == 1f && overviewEndpoint == null)
                FrameCompletion { timedOut ->
                    animation.removeCallbacks(overviewCommitTimeout)
                    if (generation == token && token == uiGeneration.get() && destination == Protocol.GESTURE_RECENTS) {
                        if (timedOut) closeCurrent(true)
                        else runCatching { session?.overviewSettled(sessionId) }.onFailure { closeCurrent(true) }
                    }
                }.also { overviewEndpoint = it; animation.postDelayed(overviewCommitTimeout, 160) }
                else null
            val ack = (gate ?: overviewGate)?.let { gateValue ->
                object : IFrameCommit.Stub() {
                    override fun committed(committedId: Long) {
                        authenticate()
                        if (committedId == sessionId) animation.post {
                            if (generation == token) gateValue.surfaceCommitted()
                        }
                    }
                }
            }
            if (!shellDriven) session?.frame(id, taskIds, frameBounds, frameAlphas, frameRadii,
                // Use the original settlement fraction, not the geometry segment after a re-layout.
                renderedProgress, destination, if (overview) p else 0f, if (overview) overviewBlend else 0f, ack)
            if (catalogueReady && !shellDriven && overview && raw == 1f && !previewRequested)
                prepareOverviewPreviews(token)
        } catch (_: RuntimeException) { closeCurrent(true) }
        catch (_: android.os.RemoteException) { closeCurrent(true) }
    }
    private fun prepareOverviewPreviews(token: Long) {
        previewRequested = true
        val cycle = overviewCycle
        main.post prepare@ {
            if (token != uiGeneration.get() || cycle != overviewCycle) return@prepare
            val ui = host as? PreviewHost
            if (ui == null) {
                onOverviewPreviewDrawn(token, cycle, false)
                return@prepare
            }
            // Keep Shell's backdrop intact until the same ViewRoot has drawn both
            // the aligned previews and its own blur. Never race two blur clocks.
            overviewBackdrop?.progress(1f)
            ui.progress(1f)
            ui.showLivePreviews()
            ui.previewFrameSubmitted { drawn -> onOverviewPreviewDrawn(token, cycle, drawn) }
        }
    }
    private fun onOverviewPreviewDrawn(token: Long, cycle: Long, drawn: Boolean) {
        animation.post {
            if (token != uiGeneration.get() || cycle != overviewCycle || session == null) return@post
            if (!drawn) { closeCurrent(true); return@post }
            val handoff = FrameMotion { fraction ->
                overviewBlend = fraction
                frame(1f)
            }
            overviewHandoff = handoff
            handoff.start(96) { t -> MotionTiming.reveal(t, 0f, 1f) }
        }
    }
    private fun clearOverviewHandoff() {
        overviewCycle++
        overviewHandoff?.close(); overviewHandoff = null
        overviewEndpoint?.cancel(); overviewEndpoint = null
        animation.removeCallbacks(overviewCommitTimeout)
        previewRequested = false; overviewBlend = 0f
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
            val end = if (dragging) cards.getValue(task.id).bounds else settleTargets.getValue(task.id)
            frameGeometry[offset + 4] = start.left; frameGeometry[offset + 5] = start.top
            frameGeometry[offset + 6] = start.right; frameGeometry[offset + 7] = start.bottom
            frameGeometry[offset + 8] = end.left; frameGeometry[offset + 9] = end.top
            frameGeometry[offset + 10] = end.right; frameGeometry[offset + 11] = end.bottom
        }
    }
    fun continueAsHistory(sessionId: Long, show: () -> Unit, unavailable: () -> Unit) {
        main.post {
            if (startingId != sessionId || catalogueId != sessionId || !active) {
                unavailable(); return@post
            }
            startingId = 0L
            uiGeneration.incrementAndGet() // Invalidate queued live UI updates without hiding the panel.
            catalogueId = 0L; catalogue = emptyList(); thumbnailsRequested.clear(); inputDown = 0L
            host?.setOnGeometryChanged(null)
            active = false
            animation.post { if (id == sessionId) closeCurrent(false) }
            show()
        }
    }
    fun ended(sessionId: Long) {
        if (sessionId == startingId) {
            startingId = 0L
            val token = uiGeneration.incrementAndGet()
            main.post {
                if (token == uiGeneration.get()) {
                    inputDown = 0L
                    catalogueId = 0L; catalogue = emptyList(); thumbnailsRequested.clear()
                    overviewBackdrop?.hide()
                    host?.setOnGeometryChanged(null); host?.hide(); environment?.invoke(0f)
                    active = false
                }
            }
        }
        animation.post {
            if (earlyGesture?.first == sessionId) earlyGesture = null
            if (earlyTakeover?.sessionId == sessionId) earlyTakeover = null
            if (sessionId == id) closeCurrent(false)
        }
    }
    private var lastHomeTap = 0L // Main-thread only; duplicate acknowledgements cannot relaunch.
    fun homeTap(sessionId: Long, component: String, x: Float, y: Float, time: Long) {
        main.post {
            if (!active || startingId != sessionId || time <= lastHomeTap) return@post
            lastHomeTap = time
            homeTileTap?.invoke(component, x, y)
        }
    }
    fun overviewInput(sessionId: Long, action: Int, x: Float, y: Float, down: Long, time: Long) {
        val token = uiGeneration.get()
        animation.post {
            if (sessionId != id || session == null || overviewEndpoint != null ||
                (destination != Protocol.GESTURE_RECENTS && destination != Protocol.GESTURE_HOME && !joinedWindows)) return@post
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
        catalogueReady = false
        shellDriven = false
        joinedWindows = false
        endpoint?.cancel(); endpoint = null
        clearOverviewHandoff()
        animation.removeCallbacks(commitTimeout)
        pendingGesture = null; gestureQueued = false
        choreographer.removeFrameCallback(gestureFrame)
        motion?.close(); motion = null
        tasks.forEach { it.leash.release() }; tasks = emptyList()
        taskIds = IntArray(0); frameGeometry = FloatArray(0); frameOutput = FloatArray(0)
        frameBounds = emptyArray(); frameAlphas = FloatArray(0); frameRadii = FloatArray(0)
        settleAlphas = FloatArray(0); settleRadii = FloatArray(0)
        geometry.clear(); settleTargets.clear(); cards = emptyMap()
        previousSamples = emptyArray(); velocities = emptyArray(); closing = emptyList(); sampleTime = 0L
        main.post {
            if (token == uiGeneration.get()) {
                inputDown = 0L
                catalogueId = 0L; catalogue = emptyList(); thumbnailsRequested.clear()
                if (!HistoryAnimation.active) overviewBackdrop?.hide()
                host?.setOnGeometryChanged(null); host?.hide(); environment?.invoke(0f)
                active = false
            }
        }
    }
    override fun close() {
        val token = uiGeneration.incrementAndGet()
        startingId = 0L
        animation.post { earlyGesture = null; earlyTakeover = null; closeCurrent(true) }
        main.post {
            if (token == uiGeneration.get()) {
                inputDown = 0L
                if (!HistoryAnimation.active) overviewBackdrop?.hide()
                host?.setOnGeometryChanged(null); host?.hide(); environment?.invoke(0f)
                active = false
            }
        }
    }
    fun destroy() { close(); animation.post { thread.quitSafely() } }
}
