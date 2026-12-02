package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.animation.ValueAnimator;
import android.util.Log;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.bridge.TransitionLease;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/** Experimental two-task HOME transitions only. Everything else fails open. */
final class HomeTransitionController {
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final ConcurrentHashMap<IBinder, Owned> active = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private volatile boolean lifecycleHooksReady;
    private record Candidate(SurfaceControl leash, SurfaceControl root, Rect bounds,
                             Point offset, String app) {}

    HomeTransitionController(Context context, Handler main, BridgeClient client) {
        this.context = context;
        this.main = main;
        this.client = client;
    }
    void ready() { lifecycleHooksReady = true; }
    private final class Owned {
        final IBinder token;
        final long id;
        final SurfaceControl leash;
        final SurfaceControl root;
        final SurfaceControl animationLeash;
        final Method remove;
        final Point offset;
        final Rect bounds;
        final Object callback;
        final Method finish;
        final TransitionLease lease;
        final Runnable timeout;
        volatile boolean consumed;
        Owned(IBinder token, long id, Candidate candidate, SurfaceControl animationLeash,
              Method remove, Object callback, Method finish, Executor shell) {
            this.token = token; this.id = id; this.leash = candidate.leash();
            this.root = candidate.root(); this.animationLeash = animationLeash; this.remove = remove;
            this.offset = candidate.offset(); this.bounds = candidate.bounds();
            this.callback = callback; this.finish = finish;
            lease = new TransitionLease(shell, reason -> complete());
            timeout = () -> lease.finish(TransitionLease.Reason.TIMEOUT);
        }
        void complete() {
            active.remove(token, this);
            main.removeCallbacks(timeout);
            client.cancel(id);
            try (SurfaceControl.Transaction reset = new SurfaceControl.Transaction()) {
                if (leash.isValid() && root.isValid()) reset.reparent(leash, root)
                    .setPosition(leash, offset.x, offset.y);
                if (animationLeash.isValid()) remove.invoke(reset, animationLeash);
                reset.apply();
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Surface restore failed; finishing transition", error);
            } finally {
                animationLeash.release();
                // WMShell applies its finishTransaction. Never apply or close that transaction here.
                if (!consumed) {
                    try { finish.invoke(callback, new Object[]{null}); }
                    catch (ReflectiveOperationException error) {
                        Log.e("IoncherHook", "Shell completion failed", error);
                    }
                }
            }
        }
    }
    boolean tryStart(Object handler, Object[] args) {
        if (!lifecycleHooksReady || !active.isEmpty() || !client.canAnimate() ||
            !ValueAnimator.areAnimatorsEnabled()) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked()) return false;
        Owned owned = null;
        SurfaceControl wrapper = null;
        boolean claimed = false;
        try {
            Object info = args[1];
            if (info == null) return false;
            Candidate candidate = candidate(info);
            if (candidate == null || active.containsKey((IBinder) args[0])) return false;
            Executor shell = (Executor) field(handler, "mMainExecutor");
            Class<?> finishType = Class.forName(
                "com.android.wm.shell.transition.Transitions$TransitionFinishCallback",
                false, handler.getClass().getClassLoader());
            Method finish = java.util.Arrays.stream(finishType.getMethods())
                .filter(m -> m.getName().equals("onTransitionFinished") && m.getParameterCount() == 1)
                .findFirst().orElseThrow();
            Object callback = args[args.length - 1];
            if (!finishType.isInstance(callback)) return false;
            SurfaceControl.Transaction start = (SurfaceControl.Transaction) args[args.length - 3];
            // Validate private cleanup API before creating a layer or claiming a transition.
            Method remove = SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class);
            Class<?> builderType = Class.forName("android.view.SurfaceControl$Builder");
            Object builder = builderType.getConstructor().newInstance();
            builderType.getMethod("setName", String.class).invoke(builder, "Ioncher HOME animation");
            builderType.getMethod("setParent", SurfaceControl.class).invoke(builder, candidate.root());
            builderType.getMethod("setContainerLayer").invoke(builder);
            wrapper = (SurfaceControl) builderType.getMethod("build").invoke(builder);
            Executor deferredShell = command -> {
                if (!main.post(() -> shell.execute(command)))
                    throw new java.util.concurrent.RejectedExecutionException("Main looper unavailable");
            };
            owned = new Owned((IBinder) args[0], ids.incrementAndGet(), candidate, wrapper,
                remove, callback, finish, deferredShell);
            Owned session = owned;
            ITransitionFinish completion = new ITransitionFinish.Stub() {
                @Override public void finish(long id) {
                    client.authenticateLauncher();
                    if (id == session.id) session.lease.finish(TransitionLease.Reason.FINISHED);
                }
            };
            // Install all recovery paths before mutating a surface or publishing it.
            if (active.putIfAbsent(owned.token, owned) != null) {
                discard(wrapper, remove);
                return false;
            }
            if (!main.postDelayed(owned.timeout, 800)) {
                active.remove(owned.token, owned);
                discard(wrapper, remove);
                return false;
            }
            claimed = true;
            start.reparent(candidate.leash(), wrapper).setPosition(candidate.leash(), 0, 0)
                .setPosition(wrapper, candidate.bounds().left, candidate.bounds().top)
                .setLayer(wrapper, 10).setVisibility(wrapper, true);
            start.apply();
            if (!client.animate(owned.id, wrapper, candidate.bounds(), candidate.app(),
                completion, () -> !session.lease.isDone()))
                owned.lease.finish(TransitionLease.Reason.CLIENT_DIED);
            return true;
        } catch (Throwable error) {
            Log.w("IoncherHook", "Experimental HOME adapter failed", error);
            if (claimed && owned != null) {
                owned.lease.finish(TransitionLease.Reason.CANCELLED);
                return true;
            }
            if (wrapper != null) {
                try {
                    discard(wrapper, SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class));
                } catch (ReflectiveOperationException cleanup) { wrapper.release(); }
            }
            return false;
        }
    }
    void clientDied() {
        for (Owned session : active.values()) session.lease.finish(TransitionLease.Reason.CLIENT_DIED);
    }
    void merged(IBinder target) {
        Owned session = active.get(target);
        if (session != null) session.lease.finish(TransitionLease.Reason.CANCELLED);
    }
    void consumed(IBinder token) {
        Owned session = active.get(token);
        if (session != null) {
            session.consumed = true;
            session.lease.finish(TransitionLease.Reason.CONSUMED);
        }
    }
    private Candidate candidate(Object info) throws Exception {
        int type = (Integer) call(info, "getType");
        if ((type != 2 && type != 3 && type != 4) || (Integer) call(info, "getFlags") != 0 ||
            (Integer) call(info, "getRootCount") != 1) return null;
        List<?> changes = (List<?>) call(info, "getChanges");
        if (changes.size() != 2) return null;
        Object root = info.getClass().getMethod("getRoot", int.class).invoke(info, 0);
        if ((Integer) call(root, "getDisplayId") != 0) return null;
        Point rootOffset = (Point) call(root, "getOffset");
        if (rootOffset.x != 0 || rootOffset.y != 0) return null;
        Object home = null, app = null;
        for (Object change : changes) {
            if (call(change, "getParent") != null) return null;
            // Allow only wallpaper-show / fills-task metadata. Reject all unknown feature flags.
            int flags = (Integer) call(change, "getFlags");
            if ((flags & ~(1 | (1 << 10) | (1 << 20))) != 0) return null;
            if (!call(change, "getStartRotation").equals(call(change, "getEndRotation"))) return null;
            ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
            if (task == null) return null;
            Object configuration = task.getClass().getField("configuration").get(task);
            Object window = configuration.getClass().getField("windowConfiguration").get(configuration);
            if ((Integer) call(window, "getWindowingMode") != 1) return null;
            int mode = (Integer) call(change, "getMode");
            if (task.baseActivity != null && task.baseActivity.getPackageName().equals(Protocol.LAUNCHER_PACKAGE)
                && (mode == 1 || mode == 3)) {
                if (home != null) return null;
                home = change;
            } else if ((mode == 2 || mode == 4) && task.baseActivity != null) {
                if (app != null || (Integer) call(window, "getActivityType") != 1) return null;
                app = change;
            } else return null;
        }
        if (home == null || app == null) return null;
        Rect bounds = new Rect((Rect) call(app, "getStartAbsBounds"));
        Point offset = new Point((Point) call(app, "getEndRelOffset"));
        if (bounds.width() < 1 || bounds.height() < 1 || bounds.width() > 16384 ||
            bounds.height() > 16384 || offset.x != bounds.left || offset.y != bounds.top) return null;
        SurfaceControl leash = (SurfaceControl) call(app, "getLeash");
        if (!leash.isValid()) return null;
        ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(app, "getTaskInfo");
        SurfaceControl rootLeash = (SurfaceControl) call(root, "getLeash");
        if (!rootLeash.isValid()) return null;
        return new Candidate(leash, rootLeash, bounds, offset, task.baseActivity.getPackageName());
    }
    private static void discard(SurfaceControl wrapper, Method remove) {
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            if (wrapper.isValid()) { remove.invoke(tx, wrapper); tx.apply(); }
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w("IoncherHook", "Unused animation layer cleanup failed", error);
        } finally { wrapper.release(); }
    }
    private static Object call(Object object, String method) throws Exception {
        return object.getClass().getMethod(method).invoke(object);
    }
    private static Object field(Object object, String name) throws Exception {
        Class<?> type = object.getClass();
        while (type != null) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object); }
            catch (NoSuchFieldException absent) { type = type.getSuperclass(); }
        }
        throw new NoSuchFieldException(name);
    }
}
