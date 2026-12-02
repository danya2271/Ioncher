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
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.WindowManager;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.Protocol;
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
    private Object monitor, receiver;
    private Method pilfer;
    private volatile Session active;
    private float downY;
    private volatile long downTime;
    private long lastMove;
    private volatile boolean candidate;
    private volatile boolean failed;
    private float previousY, velocity;
    private final String descriptor = "android.view.IRecentsAnimationRunner";

    InteractiveRecents(Context context, Handler main, BridgeClient client, RecentsAccess access) {
        this.context = context; this.main = main; this.client = client; this.access = access;
        access.onRequest(this::adaptRequest);
    }
    void install(ClassLoader loader) {
        main.post(() -> {
            try {
                Class<?> monitorType = Class.forName("android.view.InputMonitor");
                Class<?> listenerType = Class.forName(
                    "com.android.systemui.shared.system.InputChannelCompat$InputEventListener", false, loader);
                Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, (proxy, method, args) -> {
                    if (method.getName().equals("onInputEvent")) {
                        try { if (args[0] instanceof MotionEvent event) input(event); }
                        catch (Throwable error) {
                            Log.e("IoncherHook", "Gesture disabled after input error", error);
                            failed = true;
                            if (active != null) active.finish(false);
                        }
                    }
                    return null;
                });
                Class<?> manager = Class.forName("android.hardware.input.InputManagerGlobal");
                monitor = manager.getMethod("monitorGestureInput", String.class, int.class)
                    .invoke(manager.getMethod("getInstance").invoke(null), "Ioncher gestures", 0);
                pilfer = monitorType.getMethod("pilferPointers");
                Object channel = monitorType.getMethod("getInputChannel").invoke(monitor);
                receiver = Class.forName("com.android.systemui.shared.system.InputChannelCompat$InputEventReceiver", false, loader)
                    .getConstructor(Class.forName("android.view.InputChannel"), Looper.class,
                        Choreographer.class, listenerType)
                    .newInstance(channel, Looper.getMainLooper(), Choreographer.getInstance(), listener);
                Log.i("IoncherHook", "Input monitor installed; gestures require explicit client opt-in");
            } catch (Throwable error) {
                Log.w("IoncherHook", "Input monitor unavailable; stock navigation retained", error);
                if (monitor != null) try { monitor.getClass().getMethod("dispose").invoke(monitor); }
                catch (ReflectiveOperationException ignored) { /* Setup did not claim input. */ }
                monitor = null;
            }
        });
    }
    boolean available() { return !failed && monitor != null && access.ready() && access.canAdaptRequest(); }
    private synchronized void adaptRequest(Object[] args) {
        if (!candidate || active != null || !available() || !client.canRecents() ||
            SystemClock.uptimeMillis() - downTime > 400 || args.length != 5) return;
        Session session = null;
        boolean adapted = false;
        try {
            if (!(args[0] instanceof PendingIntent original) || args[4] == null) return;
            int resource = context.getResources().getIdentifier("config_recentsComponentName", "string", "android");
            ComponentName stock = resource == 0 ? null : ComponentName.unflattenFromString(
                context.getString(resource));
            if (stock == null || !stock.getPackageName().equals(original.getCreatorPackage())) return;
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked()) return;
            session = new Session(ids.incrementAndGet());
            Object runner = session.prepareRunner();
            PendingIntent home = session.homeIntent();
            Intent fillIn = new Intent();
            session.prepareStockCancellation(args[4]);
            // Recovery is armed before publishing the runner or modifying arguments.
            if (!main.postDelayed(session.timeout, 1500)) return;
            active = session;
            args[0] = home;
            args[1] = fillIn;
            // Preserve Shell's transient-launch/source/timing options from Quickstep.
            args[3] = null;
            args[4] = runner;
            adapted = true;
            session.notifyStockCancelled();
            Log.i("IoncherHook", "Adopted stock Shell recents request");
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (adapted) {
                // Keep the armed timeout if anything fails after ownership changed.
                session.finish(false);
                Log.w("IoncherHook", "Adopted recents request cancelled", error);
            } else {
                if (session != null) main.removeCallbacks(session.timeout);
                Log.w("IoncherHook", "Recents request unchanged; stock retained", error);
            }
        }
    }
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
    private void input(MotionEvent event) throws Exception {
        if (event.getPointerCount() != 1) {
            candidate = false; if (active != null) active.finish(false); return;
        }
        float y = event.getY();
        int height = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds().height();
        float density = context.getResources().getDisplayMetrics().density;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                if (active != null) return;
                candidate = y >= height - 28 * density && eligible();
                if (candidate) Log.i("IoncherHook", "Ioncher bottom-edge gesture candidate");
                downY = y; downTime = event.getEventTime();
                lastMove = downTime; previousY = y; velocity = 0;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!candidate) return;
                long dt = event.getEventTime() - lastMove;
                if (dt > 0) velocity = (previousY - y) * 1000f / dt;
                if (Math.abs(previousY - y) > 2 * density) lastMove = event.getEventTime();
                previousY = y;
                // Quickstep already requested Shell preparation on DOWN. Its request
                // is adopted above; never race it with another transition from MOVE.
                if (active != null) active.progress((downY - y) / (height * .55f));
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                candidate = false;
                if (active == null) return;
                float p = Math.max(0, Math.min(1, (downY - y) / (height * .55f)));
                boolean cancelled = event.getActionMasked() == MotionEvent.ACTION_CANCEL || p < .10f;
                boolean held = event.getEventTime() - downTime > 320 &&
                    (event.getEventTime() - lastMove > 100 || Math.abs(velocity) < 500 * density);
                active.destination = cancelled ? Protocol.GESTURE_CANCEL :
                    held ? Protocol.GESTURE_RECENTS : Protocol.GESTURE_HOME;
                active.progress(p);
            }
        }
    }
    void clientDied() { main.post(() -> { candidate = false; if (active != null) active.finish(false); }); }
    private final class Session {
        final long id;
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicBoolean controllerFinished = new AtomicBoolean();
        final AtomicBoolean stockNotified = new AtomicBoolean();
        Object stockRunner;
        Method stockCancelled;
        Object emptySnapshots;
        private record Owned(SurfaceControl app, SurfaceControl parent, SurfaceControl wrapper) {}
        final List<Owned> surfaces = new ArrayList<>();
        Object controller;
        Class<?> controllerType;
        Method finish;
        float progress;
        int destination = Protocol.GESTURE_DRAG;
        boolean published;
        final Runnable timeout = () -> finish(false);
        final IRecentsSession commands = new IRecentsSession.Stub() {
            @Override public void finish(long sessionId, boolean home) {
                client.authenticateLauncher();
                if (sessionId == id) main.post(() -> Session.this.finish(home));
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
        void prepareStockCancellation(Object original) throws ReflectiveOperationException {
            Class<?> listener = Class.forName("android.view.IRecentsAnimationRunner");
            Method cancelled = java.util.Arrays.stream(listener.getMethods())
                .filter(m -> m.getName().equals("onAnimationCanceled") && m.getParameterCount() == 2 &&
                    m.getParameterTypes()[0] == int[].class && m.getParameterTypes()[1].isArray() &&
                    m.getParameterTypes()[1].getComponentType().getName().equals("android.window.TaskSnapshot"))
                .findFirst().orElseThrow(() -> new NoSuchMethodException("Recents cancellation"));
            if (!listener.isInstance(original)) throw new IllegalArgumentException("Unexpected stock runner");
            emptySnapshots = java.lang.reflect.Array.newInstance(cancelled.getParameterTypes()[1].getComponentType(), 0);
            stockRunner = original;
            stockCancelled = cancelled;
        }
        void notifyStockCancelled() {
            if (stockRunner == null || !stockNotified.compareAndSet(false, true)) return;
            client.worker(() -> {
                try { stockCancelled.invoke(stockRunner, new int[0], emptySnapshots); }
                catch (ReflectiveOperationException | RuntimeException error) {
                    Log.w("IoncherHook", "Stock recents cancellation delivery failed", error);
                }
            });
        }
        PendingIntent homeIntent() {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(new ComponentName(Protocol.LAUNCHER_PACKAGE, "dev.ioncher.launcher.HomeActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("ioncher_recents_session", id);
            return PendingIntent.getActivity(context, 0x494F, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        // Kept for isolated Shell contract tests. Production only adapts the stock request.
        void start() {
            Log.i("IoncherHook", "Requesting interactive Shell recents transition");
            try {
                prepareRunner();
            } catch (Throwable error) {
                Log.w("IoncherHook", "Recents listener unavailable", error);
                finish(false); return;
            }
            main.postDelayed(timeout, 1500);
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
                if (done.get()) { finishController(false); return; }
                Map<?, ?> leashMap = (Map<?, ?>) privateField(controller, "mLeashMap");
                List<Bundle> tasks = new ArrayList<>();
                if (apps == null || apps.length > 32) throw new IllegalStateException("Unexpected targets");
                for (Object app : apps) {
                    SurfaceControl leash = (SurfaceControl) field(app, "leash");
                    Object window = field(app, "windowConfiguration");
                    int type = (Integer) window.getClass().getMethod("getActivityType").invoke(window);
                    int mode = (Integer) window.getClass().getMethod("getWindowingMode").invoke(window);
                    if (type == 2) continue; // Keep HOME visible beneath transformed app surfaces.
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
                        notifyStockCancelled();
                        // A short tap can end before Shell has prepared a surface.
                        if (candidate) pilfer.invoke(monitor);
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
            if (published && !done.get()) client.recentsProgress(id, progress, destination);
        }
        void cancelled() {
            if (!done.compareAndSet(false, true)) return;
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
            notifyStockCancelled();
            if (active == this) active = null;
            candidate = false;
            if (published) client.recentsEnded(id, cancelled);
            Log.i("IoncherHook", "Interactive recents completed; cancelled=" + cancelled);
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
