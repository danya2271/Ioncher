package dev.ioncher.launcher.motion

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.ioncher.bridge.IHistorySession
import dev.ioncher.bridge.ITaskThumbnail
import dev.ioncher.bridge.Protocol
import dev.ioncher.bridge.ThumbnailSpec

/** History is ordinary HOME UI, never a Shell transition parked behind a timeout. */
class HistoryAnimation(private val authenticate: () -> Unit) {
    interface Host : RecentsAnimation.Host {
        fun showHistory(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: (Int) -> Unit,
                        home: () -> Unit, visible: (List<Int>) -> Unit)
        fun adoptHistory(tasks: List<Bundle>, select: (Int) -> Unit, dismiss: (Int) -> Unit,
                         home: () -> Unit, visible: (List<Int>) -> Unit) = showHistory(tasks, select, dismiss, home, visible)
        fun thumbnail(taskId: Int, image: Bitmap?)
        fun removeTask(taskId: Int)
    }
    companion object {
        @Volatile var active = false
        var backdrop: ((Boolean, Float) -> Unit)? = null
        var backdropReturning: (() -> Unit)? = null
        var exitFrame: ((() -> Unit) -> Unit)? = null
    }
    private val main = Handler(Looper.getMainLooper())
    private var id = 0L
    private var session: IHistorySession? = null
    private var ids = emptySet<Int>()
    private val requested = mutableSetOf<Int>()
    private var progress = 0f
    private var destination = Protocol.GESTURE_DRAG
    private var motion: FrameMotion? = null
    private var token = 0L
    private var pendingAction = false
    private val actionTimeout = Runnable { closeCurrent(true) }
    fun start(sessionId: Long, tasks: Array<Bundle>, commands: IHistorySession) {
        main.post {
            if (RecentsAnimation.active) { runCatching { commands.finish(sessionId) }; return@post }
            show(sessionId, tasks, commands, false)
        }
    }
    // Called on main by RecentsAnimation before it releases the launcher-side live session.
    fun show(sessionId: Long, tasks: Array<Bundle>, commands: IHistorySession, adopted: Boolean) {
        closeCurrent(true)
        val host = RecentsAnimation.host as? Host
        if (host == null) { runCatching { commands.finish(sessionId) }; return }
        id = sessionId; session = commands; ids = tasks.map { it.getInt("taskId") }.toSet()
        val current = ++token
        progress = if (adopted) 1f else 0f
        destination = if (adopted) Protocol.GESTURE_RECENTS else Protocol.GESTURE_DRAG
        active = true
        backdrop?.invoke(true, progress)
        val selectTask: (Int) -> Unit = { select(current, it) }
        val dismissTask: (Int) -> Unit = { dismiss(current, it) }
        val home: () -> Unit = { settle(current, false) }
        val thumbnails: (List<Int>) -> Unit = { requestThumbnails(current, it) }
        if (adopted) host.adoptHistory(tasks.toList(), selectTask, dismissTask, home, thumbnails)
        else host.showHistory(tasks.toList(), selectTask, dismissTask, home, thumbnails)
        host.progress(progress)
        RecentsAnimation.environment?.invoke(progress)
    }
    fun progress(sessionId: Long, value: Float, target: Int) {
        main.post {
            if (id != sessionId || session == null || pendingAction ||
                (destination != Protocol.GESTURE_DRAG && target != Protocol.GESTURE_HOME)) return@post
            if (target == Protocol.GESTURE_DRAG) {
                progress = value; RecentsAnimation.host?.progress(value)
                RecentsAnimation.environment?.invoke(value)
                backdrop?.invoke(true, value)
            } else settle(token, target == Protocol.GESTURE_RECENTS)
        }
    }
    private fun settle(current: Long, show: Boolean) {
        if (current != token || session == null || pendingAction) return
        destination = if (show) Protocol.GESTURE_RECENTS else Protocol.GESTURE_CANCEL
        if (!show) {
            pendingAction = true
            RecentsAnimation.host?.returningHome(); backdropReturning?.invoke()
        }
        val start = progress
        val end = if (show) 1f else 0f
        motion?.close()
        motion = FrameMotion { fraction ->
            if (current == token && session != null) {
                progress = start + (end - start) * fraction
                RecentsAnimation.host?.progress(progress)
                RecentsAnimation.environment?.invoke(progress)
                backdrop?.invoke(true, progress)
                if (!show && fraction == 1f) {
                    // Dismissing in this Choreographer callback would discard the final
                    // transparent dialog buffer before ViewRoot has submitted it.
                    val finish = { if (current == token && session != null) closeCurrent(true) }
                    exitFrame?.invoke(finish) ?: finish()
                }
            }
        }
        motion?.start(320, if (show) dev.ioncher.bridge.NativeMotion::quadratic else MotionTiming::window)
    }
    private fun select(current: Long, task: Int) {
        if (current != token || task !in ids || session == null || pendingAction) return
        val host = RecentsAnimation.host ?: return
        val card = host.cardBounds(task) ?: return
        val radius = (host as? RecentsAnimation.PreviewHost)?.cardRadius(task) ?: 0f
        pendingAction = true
        motion?.close(); motion = null
        host.returningHome()
        backdropReturning?.invoke()
        // Keep the overview buffer until Shell has expanded the real task and committed.
        runCatching { session?.launchTask(id, task, android.graphics.Rect(card), radius) }
            .onFailure { closeCurrent(true) }
        main.postDelayed(actionTimeout, 2200)
    }
    private fun dismiss(current: Long, task: Int) {
        if (current != token || task !in ids || session == null || pendingAction) return
        runCatching { session?.dismissTask(id, task) }
    }
    private fun requestThumbnails(current: Long, visible: List<Int>) {
        if (current != token || session == null) return
        visible.take(3).filter { it in ids && requested.add(it) }.forEach { task ->
            val requestedId = id
            val reply = object : ITaskThumbnail.Stub() {
                override fun thumbnail(sessionId: Long, taskId: Int, image: Bitmap?) {
                    authenticate()
                    require(sessionId == requestedId && taskId == task)
                    require(image == null || (!image.isRecycled && ThumbnailSpec.dimensions(image.width, image.height) &&
                        image.config == Bitmap.Config.ARGB_8888 && !image.isMutable &&
                        image.allocationByteCount <= ThumbnailSpec.MAX_BYTES))
                    main.post {
                        if (token == current && id == sessionId && taskId in ids) {
                            requested.remove(taskId)
                            (RecentsAnimation.host as? Host)?.thumbnail(taskId, image)
                        }
                    }
                }
            }
            runCatching { session?.requestThumbnail(id, task, reply) }
        }
    }
    fun removed(sessionId: Long, task: Int) {
        main.post {
            if (id != sessionId || task !in ids || session == null) return@post
            ids = ids - task
            (RecentsAnimation.host as? Host)?.removeTask(task)
        }
    }
    fun ended(sessionId: Long) { main.post { if (id == sessionId) closeCurrent(false) } }
    fun close() { main.post { closeCurrent(true) } }
    private fun closeCurrent(notify: Boolean) {
        token++
        val previous = session
        val previousId = id
        session = null; id = 0
        main.removeCallbacks(actionTimeout)
        motion?.close(); motion = null
        requested.clear(); ids = emptySet(); pendingAction = false
        if (active) {
            RecentsAnimation.host?.hide(); RecentsAnimation.environment?.invoke(0f)
            backdrop?.invoke(false, 0f)
            active = false
        }
        if (notify && previous != null) runCatching { previous.finish(previousId) }
    }
}
