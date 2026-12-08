package dev.ioncher.hook;

import android.content.Context;
import android.graphics.Bitmap;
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
    private final Handler main;
    private final BridgeClient client;
    private final TaskCatalogue catalogue;
    private final BooleanSupplier allowed;
    private final AtomicLong ids = new AtomicLong();
    private volatile Session active;
    private final QuickSwitchController switching;
    HistoryOverview(Context context, Handler main, BridgeClient client, BooleanSupplier allowed)
            throws ReflectiveOperationException {
        this.main = main; this.client = client; this.allowed = allowed;
        catalogue = new TaskCatalogue(context);
        switching = new QuickSwitchController(new QuickSwitchController.Tasks() {
            @Override public boolean allowed() { return active == null && allowed.getAsBoolean(); }
            @Override public List<Integer> recent() throws ReflectiveOperationException {
                return catalogue.load().stream().map(TaskCatalogue.Task::id).toList();
            }
            @Override public int foreground() { return catalogue.foregroundTask(); }
            @Override public boolean launch(int task, int direction) throws ReflectiveOperationException {
                return catalogue.switchTask(task, direction);
            }
        }, (action, delay) -> main.postDelayed(() -> client.worker(() -> {
            try { action.run(); }
            catch (RuntimeException error) { Log.w("IoncherHook", "Quick switch acknowledgement failed", error); }
        }), delay), SystemClock::uptimeMillis);

    }
    boolean active() { return active != null; }
    boolean allowed() { return allowed.getAsBoolean(); }
    void checkForeground() { if (active != null && !catalogue.homeOnTop()) close(); }
    long begin() {
        return begin(catalogue.homeOnTop());
    }
    long begin(android.app.ActivityManager.RunningTaskInfo foreground) {
        // ProviderInput just selected this snapshot. Revalidate before publication, not
        // with a second synchronous task query on the direction-lock input sample.
        return begin(ForegroundTasks.isHome(foreground));
    }
    private long begin(boolean homeOnTop) {
        if (active != null || !homeOnTop || !allowed.getAsBoolean()) return 0;
        Session session = new Session(ids.incrementAndGet());
        if (!main.postDelayed(session.timeout, 1500)) return 0;
        active = session;
        client.worker(() -> {
            try {
                if (active != session || session.closed.get()) return;
                switching.reset();
                List<TaskCatalogue.Task> tasks = catalogue.load();
                main.post(() -> {
                    if (active != session || session.closed.get() || !allowed.getAsBoolean() || !catalogue.homeOnTop()) {
                        session.close(); return;
                    }
                    session.ids = tasks.stream().map(TaskCatalogue.Task::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
                    session.published = true;
                    main.removeCallbacks(session.timeout);
                    main.postDelayed(session.timeout, 120000);
                    client.historyStarted(session.id, tasks.stream().map(TaskCatalogue.Task::bundle).toArray(Bundle[]::new), session.commands);
                    client.historyProgress(session.id, session.progress, session.destination);
                });
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Task catalogue unavailable", error); main.post(session::close);
            }
        });
        return session.id;
    }
    void progress(long id, float value, int destination) {
        Session session = active;
        if (session == null || session.id != id || session.closed.get()) return;
        session.progress = Math.max(0, Math.min(1, value)); session.destination = destination;
        if (session.published) client.historyProgress(id, session.progress, destination);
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
        final Set<Integer> thumbnails = java.util.concurrent.ConcurrentHashMap.newKeySet();
        volatile Set<Integer> ids = Set.of();
        volatile boolean published;
        float progress;
        int destination = Protocol.GESTURE_DRAG;
        final Runnable timeout = this::close;
        Session(long id) { this.id = id; }
        void close() {
            if (!closed.compareAndSet(false, true)) return;
            main.removeCallbacks(timeout);
            if (active == this) active = null;
            if (published) client.historyEnded(id);
        }
        boolean valid(int task) {
            return active == this && !closed.get() && ids.contains(task) && allowed.getAsBoolean();
        }
        final IHistorySession commands = new IHistorySession.Stub() {
            @Override public void finish(long token) {
                client.authenticateLauncher(); if (token == id) main.post(Session.this::close);
            }
            @Override public void launchTask(long token, int task) {
                client.authenticateLauncher();
                if (token != id || !valid(task) || !mutation.compareAndSet(false, true)) return;
                client.worker(() -> {
                    try {
                        if (valid(task) && catalogue.homeOnTop() && catalogue.load().stream().anyMatch(t -> t.id() == task)) {
                            main.post(Session.this::close);
                            catalogue.launch(task);
                        }
                    } catch (ReflectiveOperationException | RuntimeException error) { Log.w("IoncherHook", "History launch refused", error); }
                    finally { mutation.set(false); }
                });
            }
            @Override public void dismissTask(long token, int task) {
                client.authenticateLauncher();
                if (token != id || !valid(task) || !mutation.compareAndSet(false, true)) return;
                client.worker(() -> {
                    try {
                        if (valid(task) && catalogue.homeOnTop() && catalogue.load().stream().anyMatch(t -> t.id() == task) &&
                            catalogue.remove(task)) {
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
                        if (!valid(task) || !catalogue.homeOnTop()) return;
                        if (catalogue.load().stream().anyMatch(t -> t.id() == task)) image = catalogue.thumbnail(task);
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
