package dev.ioncher.hook;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import dev.ioncher.bridge.IHistorySession;
import dev.ioncher.bridge.ITaskThumbnail;
import dev.ioncher.bridge.Protocol;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/** HOME overview does not hold a Shell transition open. All task APIs run on the IPC worker. */
final class HistoryOverview {
    record Selection(int task, Rect card, float radius) {
        Selection {
            HomeTransitionController.validateOverview(card, radius);
            card = new Rect(card);
        }
    }
    private final Handler main;
    private final BridgeClient client;
    private final Context context;
    private TaskCatalogue catalogue; // Worker only. Reflection isn't needed to construct the overview.
    private final BooleanSupplier allowed;
    private final AtomicLong ids = new AtomicLong();
    private volatile Session active;
    private final QuickSwitchController switching;
    HistoryOverview(Context context, Handler main, BridgeClient client, BooleanSupplier allowed) {
        this.context = context; this.main = main; this.client = client; this.allowed = allowed;
        switching = new QuickSwitchController(new QuickSwitchController.Tasks() {
            @Override public boolean allowed() { return active == null && allowed.getAsBoolean(); }
            @Override public List<Integer> recent() throws ReflectiveOperationException {
                return source().load().stream().map(TaskCatalogue.Task::id).toList();
            }
            @Override public int foreground() {
                var task = ForegroundTasks.current(context);
                return task == null ? -1 : task.taskId;
            }
            @Override public boolean launch(int task, int direction) throws ReflectiveOperationException {
                return source().switchTask(task, direction);
            }
        }, (action, delay) -> main.postDelayed(() -> client.worker(() -> {
            try { action.run(); }
            catch (RuntimeException error) { Log.w("IoncherHook", "Quick switch acknowledgement failed", error); }
        }), delay), SystemClock::uptimeMillis);

    }
    private TaskCatalogue source() throws ReflectiveOperationException {
        if (catalogue == null) catalogue = new TaskCatalogue(context);
        return catalogue;
    }
    private boolean homeOnTop() { return ForegroundTasks.isHome(ForegroundTasks.current(context)); }
    boolean active() { return active != null; }
    boolean allowed() { return allowed.getAsBoolean(); }
    void checkForeground() {
        Session session = active;
        if (session != null && SystemClock.uptimeMillis() >= session.checkAfter &&
            (!session.allowed() || (!session.mutation.get() && !homeOnTop()))) main.post(session::close);
    }
    long begin() { return begin(homeOnTop()); }
    long begin(android.app.ActivityManager.RunningTaskInfo foreground) {
        // Reuse the direction-lock snapshot. Revalidate before publication.
        return begin(ForegroundTasks.isHome(foreground));
    }
    private long begin(boolean homeOnTop) {
        if (active != null || !homeOnTop || !allowed.getAsBoolean()) return 0;
        Session session = new Session(ids.incrementAndGet(), allowed, 0);
        if (!main.postDelayed(session.timeout, 1500)) return 0;
        active = session;
        client.worker(() -> {
            try {
                if (active != session || session.closed.get()) return;
                switching.reset();
                TaskCatalogue catalogue = source();
                List<TaskCatalogue.Task> tasks = catalogue.load();
                boolean stillHome = catalogue.homeOnTop();
                main.post(() -> {
                    if (active != session || session.closed.get() || !session.allowed() || !stillHome) {
                        session.close(); return;
                    }
                    session.publish(catalogue, tasks, 0);
                });
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Task catalogue unavailable", error); main.post(session::close);
            }
        });
        return session.id;
    }
    /** The visual overview is already settled on HOME; drop the live Shell controller. */
    boolean adopt(long recentsId, TaskCatalogue source, List<TaskCatalogue.Task> tasks,
                  BooleanSupplier stillAllowed, Selection selection) {
        if (!stillAllowed.getAsBoolean()) return false;
        close();
        Session session = new Session(ids.incrementAndGet(), stillAllowed, SystemClock.uptimeMillis() + 500);
        session.progress = 1f;
        session.destination = Protocol.GESTURE_RECENTS;
        active = session;
        if (!session.publish(source, tasks, recentsId)) return false;
        if (selection != null) session.launch(selection);
        return true;
    }
    void progress(long id, float value, int destination) {
        Session session = active;
        if (session == null || session.id != id || session.closed.get()) return;
        session.progress = Math.max(0, Math.min(1, value)); session.destination = destination;
        if (session.published) client.historyProgress(id, session.progress, destination);
    }
    void abandonDrag(long id) {
        Session session = active;
        if (session != null && session.id == id && session.destination == Protocol.GESTURE_DRAG)
            session.close();
    }
    boolean show(boolean toggle) {
        if (active != null) { if (toggle) active.close(); return true; }
        long id = begin();
        if (id == 0) return false;
        progress(id, 1f, Protocol.GESTURE_RECENTS); return true;
    }
    void close() { Session session = active; if (session != null) session.close(); }
    void goHome() {
        Session session = active;
        if (session != null) progress(session.id, session.progress, Protocol.GESTURE_HOME);
    }
    void quickSwitch(int direction) {
        if (direction != -1 && direction != 1) throw new IllegalArgumentException("Invalid switch direction");
        if (!allowed.getAsBoolean() || active != null) return;
        client.worker(() -> {
            try { switching.request(direction); }
            catch (RuntimeException error) { Log.w("IoncherHook", "Quick switch refused", error); }
        });
    }
    private final class Session {
        final long id;
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicBoolean mutation = new AtomicBoolean();
        final Runnable launchCompleted = this::close;
        final Set<Integer> thumbnails = java.util.concurrent.ConcurrentHashMap.newKeySet();
        volatile Set<Integer> ids = Set.of();
        volatile boolean published;
        private final BooleanSupplier enabled;
        final long checkAfter;
        private TaskCatalogue tasks; // Published before sending the commands.
        float progress;
        int destination = Protocol.GESTURE_DRAG;
        final Runnable timeout = this::close;
        Session(long id, BooleanSupplier enabled, long checkAfter) {
            this.id = id; this.enabled = enabled; this.checkAfter = checkAfter;
        }
        boolean allowed() { return enabled.getAsBoolean(); }
        boolean publish(TaskCatalogue source, List<TaskCatalogue.Task> inventory, long recentsId) {
            tasks = source;
            ids = inventory.stream().map(TaskCatalogue.Task::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
            main.removeCallbacks(timeout);
            if (!main.postDelayed(timeout, 120000)) { close(); return false; }
            published = true;
            client.historyStarted(id, recentsId, inventory.stream().map(TaskCatalogue.Task::bundle).toArray(Bundle[]::new), commands);
            if (recentsId == 0) client.historyProgress(id, progress, destination);
            return true;
        }
        void close() {
            if (!closed.compareAndSet(false, true)) return;
            main.removeCallbacks(timeout);
            client.cancelOverview(launchCompleted);
            if (active == this) active = null;
            if (published) client.historyEnded(id);
        }
        boolean valid(int task) {
            return active == this && !closed.get() && ids.contains(task) && allowed();
        }
        void launch(Selection selection) {
            int task = selection.task();
            if (!valid(task) || !mutation.compareAndSet(false, true)) return;
            client.worker(() -> {
                boolean waiting = false;
                try {
                    if (!valid(task) || !tasks.homeOnTop()) return;
                    TaskCatalogue.Task selected = tasks.load().stream().filter(t -> t.id() == task).findFirst().orElse(null);
                    if (selected == null || !valid(task)) return;
                    boolean prepared = client.prepareOverview(task, selected.app(), selection.card(), selection.radius(), launchCompleted);
                    if (!valid(task)) return;
                    waiting = tasks.launch(task) && prepared;
                } catch (ReflectiveOperationException | RuntimeException error) {
                    Log.w("IoncherHook", "History launch refused", error);
                } finally {
                    if (!waiting) main.post(this::close);
                }
            });
        }
        final IHistorySession commands = new IHistorySession.Stub() {
            @Override public void finish(long token) {
                client.authenticateLauncher(); if (token == id) main.post(Session.this::close);
            }
            @Override public void launchTask(long token, int task, Rect card, float radius) {
                client.authenticateLauncher();
                if (token == id && ids.contains(task)) launch(new Selection(task, card, radius));
            }
            @Override public void dismissTask(long token, int task) {
                client.authenticateLauncher();
                if (token != id || !valid(task) || !mutation.compareAndSet(false, true)) return;
                client.worker(() -> {
                    try {
                        if (valid(task) && tasks.homeOnTop() && tasks.load().stream().anyMatch(t -> t.id() == task) &&
                            tasks.remove(task)) {
                            main.post(() -> {
                                if (!valid(task)) return;
                                HashSet<Integer> updated = new HashSet<>(ids); updated.remove(task); ids = Set.copyOf(updated);
                                client.historyTaskRemoved(id, task);
                            });
                        }
                    } catch (ReflectiveOperationException | RuntimeException error) { Log.w("IoncherHook", "History dismissal refused", error); }
                    finally { mutation.set(false); }
                });
            }
            @Override public void requestThumbnail(long token, int task, ITaskThumbnail callback) {
                client.authenticateLauncher();
                if (token != id || callback == null || !valid(task) || !thumbnails.add(task)) return;
                client.snapshot(() -> {
                    Bitmap image = null;
                    try {
                        if (!valid(task) || !tasks.homeOnTop()) return;
                        if (tasks.load().stream().anyMatch(t -> t.id() == task)) image = tasks.thumbnail(task);
                        if (valid(task)) callback.thumbnail(id, task, image);
                    } catch (ReflectiveOperationException | android.os.RemoteException | RuntimeException error) {
                        Log.w("IoncherHook", "History thumbnail unavailable", error);
                    } finally {
                        thumbnails.remove(task);
                        if (image != null) image.recycle();
                    }
                });
            }
        };
    }
}
