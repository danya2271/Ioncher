package dev.ioncher.hook;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;

/** Captures the live Shell handler without replacing TransitionPlayer or Quickstep globally. */
final class RecentsAccess {
    volatile Object handler;
    volatile Executor executor;
    private Method start;
    private record ShellThread(Executor executor, android.os.Looper looper) {}
    private volatile ShellThread shellThread;
    private Class<?> runner;
    private Method asInterface;
    private Method transientLaunch, sourceInfo;
    private int recentsSource;
    private PendingRecentsCancel pendingCancel;
    private volatile boolean recoveryFailed;
    private volatile boolean poseReady;
    private final java.util.Map<IBinder, GestureHandoff> handoffs = new java.util.concurrent.ConcurrentHashMap<>();
    boolean poseReady() { return poseReady; }
    boolean parallelReady() { return poseReady && start != null && start.getReturnType() == IBinder.class; }
    void execute(Runnable action) {
        Executor shell = executor;
        ShellThread owner = shellThread;
        if (owner != null && shell == owner.executor() && owner.looper() != null &&
            android.os.Looper.myLooper() == owner.looper()) action.run();
        else shell.execute(action);
    }
    /** Unlike frame dispatch, controller completion must never re-enter Shell's ready queue.
     * HandlerExecutor can run inline on its own looper. In particular onTasksAppeared runs
     * after releaseAnimSurfaces but BEFORE onMerged has removed the incoming transition.
     */
    void enqueueFinish(Runnable action) {
        Executor shell = executor;
        ShellThread owner = shellThread;
        if (owner != null && shell == owner.executor() && owner.looper() != null &&
            android.os.Looper.myLooper() == owner.looper()) {
            if (!new android.os.Handler(owner.looper()).post(action))
                throw new java.util.concurrent.RejectedExecutionException("Shell looper stopped");
        } else shell.execute(action);
    }
    void handoff(IBinder runner, GestureHandoff value) {
        if (handoffs.size() >= 1) throw new IllegalStateException("Gesture handoff already pending");
        handoffs.put(runner, value);
    }
    void clearHandoff(IBinder runner) { handoffs.remove(runner); }

    void install(HookRuntime hooks, ClassLoader loader) {
        try {
            Class<?> transitions = Class.forName("com.android.wm.shell.transition.Transitions", false, loader);
            Class<?> handlerType = Class.forName("com.android.wm.shell.transition.Transitions$TransitionHandler", false, loader);
            Class<?> recentsType = Class.forName("com.android.wm.shell.recents.RecentsTransitionHandler", false, loader);
            runner = Class.forName("android.view.IRecentsAnimationRunner", false, loader);
            try {
                Class<?> change = Class.forName("android.window.TransitionInfo$Change", false, loader);
                Class<?> info = Class.forName("android.window.TransitionInfo", false, loader);
                Class<?> tx = android.view.SurfaceControl.Transaction.class;
                Class<?> util = Class.forName("com.android.wm.shell.util.TransitionUtil", false, loader);
                Method target = util.getMethod("newTarget", change, int.class, info, tx, android.util.ArrayMap.class);
                hooks.afterSuccess(target, (receiver, args) -> {
                    for (GestureHandoff value : java.util.List.copyOf(handoffs.values())) {
                        try { value.target(args[0], args[2], (android.view.SurfaceControl.Transaction) args[3],
                            (java.util.Map<?, ?>) args[4]); }
                        catch (Exception error) {
                            recoveryFailed = true;
                            android.util.Log.w("IoncherHook", "Pose transfer unavailable; disabling gesture adapter", error);
                        }
                    }
                });
                poseReady = true;
            } catch (ReflectiveOperationException unavailable) {
                Log.w("IoncherHook", "No atomic gesture pose contract; stock handoff retained", unavailable);
            }
            pendingCancel = new PendingRecentsCancel(recentsType,
                Class.forName(recentsType.getName() + "$RecentsController", false, loader), runner);
            asInterface = Class.forName("android.view.IRecentsAnimationRunner$Stub", false, loader)
                .getMethod("asInterface", IBinder.class);
            start = recentsType.getMethod("startRecentsTransition", PendingIntent.class,
                Intent.class, Bundle.class, Class.forName("android.app.IApplicationThread", false, loader), runner);
            transientLaunch = android.app.ActivityOptions.class.getMethod("setTransientLaunch");
            sourceInfo = android.app.ActivityOptions.class.getMethod("setSourceInfo", int.class, long.class);
            recentsSource = Class.forName("android.app.ActivityOptions$SourceInfo")
                .getField("TYPE_RECENTS_ANIMATION").getInt(null);
            hooks.afterSuccess(transitions.getMethod("addHandler", handlerType), (receiver, args) -> {
                try {
                    if (recentsType.isInstance(args[0])) {
                        executor = mainExecutor(transitions, receiver);
                        handler = args[0];
                        Log.i("IoncherHook", "Live Shell recents handler captured");
                    }
                } catch (Throwable error) { Log.w("IoncherHook", "Recents handler unavailable", error); }
            });
        } catch (Throwable error) { Log.w("IoncherHook", "Interactive recents contract unavailable", error); }
    }
    boolean ready() {
        return handler != null && executor != null && start != null &&
            transientLaunch != null && sourceInfo != null && pendingCancel != null && !recoveryFailed;
    }
    void captureInitialized(android.app.Application context, ClassLoader loader) {
        if (ready()) return;
        try {
            var field = context.getClass().getDeclaredField("mInitializer");
            field.setAccessible(true);
            Object initializer = field.get(context);
            Object wm = initializer.getClass().getMethod("getWMComponent").invoke(initializer);
            // Optimized SystemUI builds can remove the outer reference from ShellTransitionImpl.
            // Dagger's actual Recents provider is an alternative known contract, validated by type.
            try {
                var providerField = wm.getClass().getDeclaredField("provideRecentsTransitionHandlerProvider");
                providerField.setAccessible(true);
                Object provider = providerField.get(wm);
                Object candidate = Class.forName("javax.inject.Provider", false, loader)
                    .getMethod("get").invoke(provider);
                Class<?> type = Class.forName("com.android.wm.shell.recents.RecentsTransitionHandler", false, loader);
                if (type.isInstance(candidate)) {
                    var exec = type.getDeclaredField("mExecutor"); exec.setAccessible(true);
                    executor = (Executor) exec.get(candidate);
                    handler = candidate;
                    Log.i("IoncherHook", "Initialized Shell recents provider captured");
                    return;
                }
            } catch (NoSuchFieldException layout) { /* Try the exported Transitions path. */ }
            Object external = Class.forName("com.android.systemui.dagger.WMComponent", false, loader)
                .getMethod("getTransitions").invoke(wm);
            Object transitions = external;
            try {
                var outer = external.getClass().getDeclaredField("this$0");
                outer.setAccessible(true); transitions = outer.get(external);
            } catch (NoSuchFieldException direct) { /* Some builds export Transitions directly. */ }
            Class<?> transitionsType = Class.forName("com.android.wm.shell.transition.Transitions", false, loader);
            if (!transitionsType.isInstance(transitions)) return;
            var handlers = transitionsType.getDeclaredField("mHandlers"); handlers.setAccessible(true);
            for (Object candidate : (java.util.List<?>) handlers.get(transitions)) {
                if (candidate.getClass().getName().equals("com.android.wm.shell.recents.RecentsTransitionHandler")) {
                    executor = mainExecutor(transitionsType, transitions);
                    handler = candidate;
                    Log.i("IoncherHook", "Initialized Shell recents handler captured");
                    return;
                }
            }
        } catch (Throwable error) { Log.w("IoncherHook", "No initialized recents handler", error); }
    }
    private static Executor mainExecutor(Class<?> type, Object object) throws Exception {
        try { return (Executor) type.getMethod("getMainExecutor").invoke(object); }
        catch (NoSuchMethodException optimized) {
            var field = type.getDeclaredField("mMainExecutor"); field.setAccessible(true);
            return (Executor) field.get(object);
        }
    }
    /** Only called on the captured Shell executor, after the start request's queue entry. */
    void cancelPending(IBinder listener) throws ReflectiveOperationException {
        try { pendingCancel.cancel(handler, listener); }
        catch (ReflectiveOperationException | RuntimeException error) {
            recoveryFailed = true;
            throw error;
        }
    }
    void recoveryFailed() { recoveryFailed = true; }
    void start(java.util.function.Supplier<PendingIntent> intent, IBinder listener,
               java.util.function.BooleanSupplier alive, java.util.function.Consumer<IBinder> requested,
               java.util.function.Consumer<Throwable> failed) {
        Executor shell = executor;
        if (!ready() || shell == null) { failed.accept(new IllegalStateException("No Shell recents")); return; }
        enqueueStart(shell, alive, () -> {
            if (!ready()) throw new IllegalStateException("Shell recents recovery unavailable");
            shellThread = new ShellThread(shell, android.os.Looper.myLooper());
            return intent.get();
        }, home -> {
            // A Binder death/cancel can arrive before this queue entry executes.
            // Never start a new Shell request after its session has relinquished admission.
            if (!ready()) throw new IllegalStateException("Shell recents recovery unavailable");
            android.app.ActivityOptions options = android.app.ActivityOptions.makeBasic();
            transientLaunch.invoke(options);
            sourceInfo.invoke(options, recentsSource, android.os.SystemClock.uptimeMillis());
            if (!alive.getAsBoolean()) return;
            Object token = start.invoke(handler, home, new Intent(), options.toBundle(), null,
                asInterface.invoke(null, listener));
            if (token instanceof IBinder transition) requested.accept(transition);
        }, failed);
    }
    static void enqueueStart(Executor shell, java.util.function.BooleanSupplier alive,
                            java.util.function.Supplier<PendingIntent> intent,
                            StartRequest request, java.util.function.Consumer<Throwable> failed) {
        var entered = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable queued = () -> {
            entered.set(true);
            try {
                if (!alive.getAsBoolean()) return;
                PendingIntent home = intent.get();
                if (!alive.getAsBoolean()) return;
                if (home == null) throw new IllegalStateException("Missing HOME launch intent");
                request.start(home);
            } catch (ReflectiveOperationException | RuntimeException error) { failed.accept(error); }
        };
        try { shell.execute(queued); }
        catch (RuntimeException error) {
            // Shell executors may run inline. A recovery callback's own failure must not
            // be mistaken for rejection and delivered to that same callback twice.
            if (entered.get()) throw error;
            failed.accept(error);
        }
    }
    @FunctionalInterface interface StartRequest { void start(PendingIntent home) throws ReflectiveOperationException; }
}
