package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.ViewConfiguration;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.RecentsGesture;
import dev.ioncher.bridge.GestureInput;
import dev.ioncher.bridge.IQuickstepInput;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Primary-display fullscreen gesture adapter. Disabled unless the user explicitly opts in. */
final class InteractiveRecents {
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final RecentsAccess access;
    private final AtomicLong ids = new AtomicLong();
    private volatile Session active;
    private final RecentsGesture gesture = new RecentsGesture();
    private final String descriptor = "android.view.IRecentsAnimationRunner";

    InteractiveRecents(Context context, Handler main, BridgeClient client, RecentsAccess access) {
        this.context = context; this.main = main; this.client = client; this.access = access;
    }
    final IQuickstepInput input = new IQuickstepInput.Stub() {
        @Override public int getProtocolVersion() { authenticateQuickstep(); return Protocol.VERSION; }
        @Override public long beginGesture(float x, float y, long time, IBinder lifetime) {
            authenticateQuickstep();
            GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
            synchronized (InteractiveRecents.this) {
                if (active != null || lifetime == null || !eligible()) return 0;
                Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                float density = context.getResources().getDisplayMetrics().density;
                if (bounds.width() >= bounds.height() || x < 0 || x > bounds.width() ||
                    y < bounds.height() - 28 * density || y > bounds.height()) return 0;
                Session session = new Session(ids.incrementAndGet());
                try {
                    // Validate all private contracts and arm recovery BEFORE Quickstep suppresses DOWN.
                    session.prepareRunner();
                    session.inputOrder = new GestureInput(time);
                    session.lifetime = lifetime;
                    session.inputDeath = () -> main.post(() -> session.finish(false));
                    lifetime.linkToDeath(session.inputDeath, 0);
                    if (!main.postDelayed(session.timeout, 1500)) {
                        lifetime.unlinkToDeath(session.inputDeath, 0);
                        return 0;
                    }
                    gesture.begin(x, y, time, bounds.height(),
                        ViewConfiguration.get(context).getScaledTouchSlop());
                    active = session;
                    session.start();
                    Log.i("IoncherHook", "Quickstep gesture admitted; recovery armed");
                    return session.id;
                } catch (ReflectiveOperationException | android.os.RemoteException | RuntimeException error) {
                    main.removeCallbacks(session.timeout);
                    if (session.inputDeath != null && lifetime.isBinderAlive())
                        lifetime.unlinkToDeath(session.inputDeath, 0);
                    if (active == session) active = null;
                    Log.w("IoncherHook", "Gesture admission rejected; stock retained", error);
                    return 0;
                }
            }
        }
        @Override public void updateGesture(long id, int action, float x, float y, long time) {
            authenticateQuickstep();
            GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
            Session session = active;
            if (session == null || session.id != id) return;
            synchronized (session) {
                if (!session.inputOrder.accept(action, time)) return;
                session.pendingInput = new InputSample(action, x, y, time);
                if (!session.inputQueued) {
                    session.inputQueued = true;
                    main.post(session::drainInput);
                }
            }
        }
        @Override public void overviewInput(long id, int action, float x, float y, long down, long time) {
            authenticateQuickstep();
            GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
            if (down < 1 || down > time || time - down > 15000 || action < 0 || action > 3)
                throw new IllegalArgumentException("Invalid overview input");
            main.post(() -> {
                Session session = active;
                if (session != null && session.id == id && session.published && !session.done.get() &&
                    session.destination == Protocol.GESTURE_RECENTS)
                    client.overviewInput(id, action, x, y, down, time);
            });
        }
    };
    private void authenticateQuickstep() {
        int uid = Binder.getCallingUid();
        try {
            int resource = context.getResources().getIdentifier("config_recentsComponentName", "string", "android");
            ComponentName stock = resource == 0 ? null : ComponentName.unflattenFromString(context.getString(resource));
            var pm = context.getPackageManager();
            var installed = pm.getApplicationInfo(Protocol.QUICKSTEP_PACKAGE, 0);
            if (stock == null || !Protocol.QUICKSTEP_PACKAGE.equals(stock.getPackageName()) ||
                uid != installed.uid ||
                (installed.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 ||
                pm.checkPermission("android.permission.MONITOR_INPUT", Protocol.QUICKSTEP_PACKAGE) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("Configured privileged system Quickstep required");
        } catch (android.content.pm.PackageManager.NameNotFoundException error) {
            throw new SecurityException("Quickstep missing", error);
        }
    }
    boolean available() { return access.ready(); }
    private boolean eligible() {
        if (!available() || !client.canRecents()) {
            Log.i("IoncherHook", "Gesture retained by stock: adapter/client not ready");
            return false;
        }
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked()) {
            Log.i("IoncherHook", "Gesture retained by stock: keyguard locked");
            return false;
        }
        // The prototype only supports the default display and gesture navigation.
        int id = context.getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
        if (id == 0 || context.getResources().getInteger(id) != 2) {
            Log.i("IoncherHook", "Gesture retained by stock: gesture navigation inactive"); return false;
        }
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        var resolved = context.getPackageManager().resolveActivity(home, 0);
        if (resolved == null || !Protocol.LAUNCHER_PACKAGE.equals(resolved.activityInfo.packageName)) {
            Log.i("IoncherHook", "Gesture retained by stock: Ioncher is not resolved HOME"); return false;
        }
        try {
            var tasks = context.getSystemService(ActivityManager.class).getRunningTasks(8);
            if (tasks.isEmpty()) return false;
            Object config = field(tasks.get(0), "configuration");
            Object window = field(config, "windowConfiguration");
            if ((Integer) window.getClass().getMethod("getWindowingMode").invoke(window) != 1 ||
                (Integer) window.getClass().getMethod("getActivityType").invoke(window) != 1) {
                Log.i("IoncherHook", "Gesture retained by stock: foreground not a fullscreen app"); return false;
            }
            return true;
        } catch (Throwable unknown) { Log.w("IoncherHook", "Gesture task contract unavailable", unknown); return false; }
    }
    void clientDied() { main.post(() -> { if (active != null) active.finish(false); }); }
    private record InputSample(int action, float x, float y, long time) {}
    private final class Session {
        final long id;
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicBoolean controllerFinished = new AtomicBoolean();
        IBinder lifetime;
        IBinder.DeathRecipient inputDeath;
        GestureInput inputOrder;
        InputSample pendingInput;
        boolean inputQueued;
        private record Owned(SurfaceControl app, SurfaceControl parent, SurfaceControl wrapper) {}
        final List<Owned> surfaces = new ArrayList<>();
        Object controller;
        Class<?> controllerType;
        Method finish;
        Method focus;
        boolean focusRequested;
        float progress;
        int destination = Protocol.GESTURE_DRAG;
        boolean published;
        String endReason = "pending";
        final Runnable timeout = () -> { endReason = "watchdog"; finish(false); };
        final IRecentsSession commands = new IRecentsSession.Stub() {
            @Override public void finish(long sessionId, boolean home) {
                client.authenticateLauncher();
                if (sessionId == id) main.post(() -> {
                    endReason = "client-finish";
                    Session.this.finish(home);
                });
            }
            @Override public void launchTask(long sessionId, int taskId) {
                client.authenticateLauncher();
                if (sessionId != id) return;
                main.post(() -> {
                    if (!taskIds.contains(taskId) || done.get()) return;
                    Session.this.finish(true, () -> client.worker(() -> {
                        try {
                            Class<?> atm = Class.forName("android.app.ActivityTaskManager");
                            Object service = atm.getMethod("getService").invoke(null);
                            Class.forName("android.app.IActivityTaskManager")
                                .getMethod("startActivityFromRecents", int.class, Bundle.class)
                                .invoke(service, taskId, new Bundle());
                        } catch (Throwable error) { Log.w("IoncherHook", "Task resume failed", error); }
                    }));
                });
            }
        };
        final List<Integer> taskIds = new ArrayList<>();
        final Binder runner = new Binder();
        Session(long id) { this.id = id; }
        void drainInput() {
            InputSample sample;
            synchronized (this) {
                sample = pendingInput;
                pendingInput = null;
                inputQueued = false;
            }
            if (active != this || done.get() || sample == null) return;
            gesture.move(sample.x(), sample.y(), sample.time());
            if (sample.action() == MotionEvent.ACTION_UP || sample.action() == MotionEvent.ACTION_CANCEL) {
                destination = gesture.end(sample.x(), sample.y(), sample.time(),
                    sample.action() == MotionEvent.ACTION_CANCEL);
                endReason = sample.action() == MotionEvent.ACTION_CANCEL ? "input-cancel" : "finger-up";
                Log.i("IoncherHook", "Quickstep release; destination=" + destination);
            }
            progress(gesture.progress());
        }
        Object prepareRunner() throws ReflectiveOperationException {
                Class<?> listener = Class.forName("android.view.IRecentsAnimationRunner");
                Object proxy = Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[]{listener},
                    (object, method, args) -> {
                        switch (method.getName()) {
                            case "asBinder": return runner;
                            case "onAnimationStart":
                                access.executor.execute(() -> started(args[0], (Object[]) args[1]));
                                break;
                            case "onAnimationCanceled": main.post(this::cancelled); break;
                            case "onTasksAppeared": main.post(() -> finish(false)); break;
                            case "toString": return "IoncherRecentsRunner";
                            case "hashCode": return System.identityHashCode(object);
                            case "equals": return object == args[0];
                            default: break;
                        }
                        return null;
                    });
                // Same-process Shell receives a typed interface; no hard-coded AIDL transaction
                // numbers or version-dependent Parcel layouts, and no copied platform stubs.
                runner.attachInterface((android.os.IInterface) proxy, descriptor);
                return proxy;
        }
        PendingIntent homeIntent() {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(new ComponentName(Protocol.LAUNCHER_PACKAGE, "dev.ioncher.launcher.HomeActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("ioncher_recents_session", id);
            return PendingIntent.getActivity(context, 0x494F, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        void start() {
            Log.i("IoncherHook", "Requesting interactive Shell recents transition");
            access.start(homeIntent(), runner, error -> {
                Log.w("IoncherHook", "Shell recents start failed; stock retained", error);
                main.post(() -> finish(false));
            });
        }
        void started(Object control, Object[] apps) {
            try {
                controllerType = Class.forName("android.view.IRecentsAnimationController");
                controller = control;
                finish = controllerType.getMethod("finish", boolean.class, boolean.class);
                focus = controllerType.getMethod("setInputConsumerEnabled", boolean.class);
                if (done.get()) { finishController(false); return; }
                Map<?, ?> leashMap = (Map<?, ?>) privateField(controller, "mLeashMap");
                List<Bundle> tasks = new ArrayList<>();
                if (apps == null || apps.length > 32) throw new IllegalStateException("Unexpected targets");
                for (Object app : apps) {
                    SurfaceControl leash = (SurfaceControl) field(app, "leash");
                    Object window = field(app, "windowConfiguration");
                    int type = (Integer) window.getClass().getMethod("getActivityType").invoke(window);
                    int mode = (Integer) window.getClass().getMethod("getWindowingMode").invoke(window);
                    if (type == 2) {
                        // Opening HOME targets start transparent in Shell's temporary leash.
                        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                            tx.setAlpha(leash, 1f).setVisibility(leash, true).apply();
                        }
                        continue;
                    }
                    if (mode != 1 || type != 1) throw new IllegalStateException("Non-fullscreen target");
                    ActivityManager.RunningTaskInfo info = (ActivityManager.RunningTaskInfo) field(app, "taskInfo");
                    if (info == null || info.baseActivity == null ||
                        Protocol.LAUNCHER_PACKAGE.equals(info.baseActivity.getPackageName())) continue;
                    Rect bounds = (Rect) field(app, "screenSpaceBounds");
                    Rect local = (Rect) field(app, "localBounds");
                    if (bounds.isEmpty()) throw new IllegalStateException("Empty target");
                    SurfaceControl taskLeash = null;
                    Method same = SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class);
                    for (var entry : leashMap.entrySet())
                        if ((Boolean) same.invoke(leash, entry.getValue())) {
                            taskLeash = (SurfaceControl) entry.getKey(); break;
                        }
                    if (taskLeash == null || !taskLeash.isValid()) throw new IllegalStateException("Unknown app leash");
                    Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
                    Object b = builder.getConstructor().newInstance();
                    builder.getMethod("setName", String.class).invoke(b, "Ioncher recents animation");
                    builder.getMethod("setParent", SurfaceControl.class).invoke(b, leash);
                    builder.getMethod("setContainerLayer").invoke(b);
                    SurfaceControl wrapper = (SurfaceControl) builder.getMethod("build").invoke(b);
                    surfaces.add(new Owned(taskLeash, leash, wrapper));
                    try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                        tx.reparent(taskLeash, wrapper).setPosition(wrapper, 0, 0).setVisibility(wrapper, true).apply();
                    }
                    Bundle task = new Bundle();
                    task.putInt("taskId", (Integer) field(app, "taskId"));
                    taskIds.add(task.getInt("taskId"));
                    task.putString("package", info.baseActivity.getPackageName());
                    task.putParcelable("bounds", new Rect(bounds));
                    task.putParcelable("local", new Rect(0, 0, local.width(), local.height()));
                    task.putParcelable("leash", wrapper);
                    tasks.add(task);
                }
                if (tasks.isEmpty() || !client.canRecents()) throw new IllegalStateException("No eligible app");
                main.post(() -> {
                    if (done.get()) return;
                    try {
                        published = true;
                        main.removeCallbacks(timeout);
                        main.postDelayed(timeout, 15000); // Covers a stuck drag/overview/client.
                        client.recentsStarted(id, tasks.toArray(new Bundle[0]), commands);
                        Log.i("IoncherHook", "Interactive recents published: " + tasks.size() + " task(s)");
                        progress(progress);
                    } catch (Throwable error) {
                        Log.w("IoncherHook", "Gesture input capture failed", error);
                        finish(false);
                    }
                });
            } catch (Throwable error) {
                Log.w("IoncherHook", "Recents target rejected; returning to app", error);
                finish(false);
            }
        }
        void progress(float value) {
            progress = Math.max(0, Math.min(1, value));
            if (published && !done.get()) {
                if (destination == Protocol.GESTURE_RECENTS && !focusRequested) {
                    focusRequested = true;
                    access.executor.execute(() -> {
                        if (done.get()) return;
                        try { focus.invoke(controller, true); }
                        catch (ReflectiveOperationException | RuntimeException error) {
                            Log.w("IoncherHook", "Overview focus unavailable; returning to app", error);
                            main.post(() -> finish(false));
                        }
                    });
                }
                client.recentsProgress(id, progress, destination);
            }
        }
        void cancelled() {
            if (!done.compareAndSet(false, true)) return;
            endReason = "shell-cancel";
            access.executor.execute(() -> { restore(); main.post(() -> cleanup(true)); });
        }
        void finish(boolean home) {
            finish(home, () -> {});
        }
        void finish(boolean home, Runnable after) {
            if (!done.compareAndSet(false, true)) return;
            access.executor.execute(() -> {
                restore();
                finishController(home);
                // Shell's finish implementation enqueues its own cleanup. Keep subsequent task
                // launches behind that queue entry so they cannot race transition completion.
                access.executor.execute(() -> main.post(() -> { cleanup(!home); after.run(); }));
            });
        }
        void finishController(boolean home) {
            if (controller == null || finish == null || !controllerFinished.compareAndSet(false, true)) return;
            try { finish.invoke(controller, home, home); }
            catch (Throwable error) { Log.e("IoncherHook", "Recents finish failed", error); }
        }
        void restore() {
            for (Owned owned : surfaces) {
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    if (owned.app().isValid() && owned.parent().isValid())
                        tx.reparent(owned.app(), owned.parent());
                    if (owned.wrapper().isValid()) SurfaceControl.Transaction.class
                        .getMethod("remove", SurfaceControl.class).invoke(tx, owned.wrapper());
                    tx.apply();
                } catch (Throwable error) { Log.w("IoncherHook", "Recents layer restore failed", error); }
                finally { owned.wrapper().release(); }
            }
            surfaces.clear();
        }
        void cleanup(boolean cancelled) {
            main.removeCallbacks(timeout);
            if (lifetime != null && inputDeath != null) lifetime.unlinkToDeath(inputDeath, 0);
            if (active == this) active = null;
            if (published) client.recentsEnded(id, cancelled);
            Log.i("IoncherHook", "Interactive recents completed; cancelled=" + cancelled +
                ", reason=" + endReason);
        }
    }
    private static Object field(Object object, String name) throws Exception {
        return object.getClass().getField(name).get(object);
    }
    private static Object privateField(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            try {
                var field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
            } catch (NoSuchFieldException ignored) { /* Check supertype. */ }
        }
        throw new NoSuchFieldException(name);
    }
}
