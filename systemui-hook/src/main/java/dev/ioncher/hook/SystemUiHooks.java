package dev.ioncher.hook;

import android.app.Application;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

final class SystemUiHooks {
    private final HookRuntime runtime;
    private final RecentsAccess recents = new RecentsAccess();
    private final OverviewProvider overview = new OverviewProvider();
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean applicationHook = new AtomicBoolean();

    SystemUiHooks(HookRuntime runtime) { this.runtime = runtime; }

    void install(String packageName, String applicationClass, ClassLoader loader) {
        if (Protocol.QUICKSTEP_PACKAGE.equals(packageName)) {
            if (Build.VERSION.SDK_INT >= 34 && Build.VERSION.SDK_INT <= 37 &&
                applicationHook.compareAndSet(false, true)) {
                new StockInputLease().install(runtime, loader);
                new QuickstepHooks(runtime).install(loader);
            }
            return;
        }
        if (!Protocol.SYSTEM_UI_PACKAGE.equals(packageName) ||
            Build.VERSION.SDK_INT < 34 || Build.VERSION.SDK_INT > 37 ||
            !applicationHook.compareAndSet(false, true)) return;
        try {
            if (applicationClass == null) throw new ClassNotFoundException("No SystemUI Application class");
            Class<?> app = Class.forName(applicationClass, false, loader);
            recents.install(runtime, loader);
            overview.install(runtime, loader);
            Method onCreate = app.getMethod("onCreate");
            runtime.afterSuccess(onCreate, (receiver, args) -> {
                try {
                    if (receiver instanceof Application context &&
                        installed.compareAndSet(false, true)) initialize(context, loader);
                } catch (Throwable error) {
                    Log.e("IoncherHook", "Adapter disabled; stock SystemUI retained", error);
                }
            });
        } catch (Throwable error) {
            Log.e("IoncherHook", "Application hook unavailable; fail open", error);
        }
    }
    private void initialize(Application context, ClassLoader loader) {
        HandlerThread thread = new HandlerThread("IoncherDiscovery");
        thread.start();
        Handler worker = new Handler(thread.getLooper());
        Handler main = new Handler(Looper.getMainLooper());
        BridgeClient client = new BridgeClient(context, main, worker, "API " + Build.VERSION.SDK_INT);
        recents.captureInitialized(context, loader);
        overview.captureInitialized(loader);
        InteractiveRecents interactive = new InteractiveRecents(context, main, client, recents);
        try { interactive.prepareQuickstepAuthentication(); }
        catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
            Log.w("IoncherHook", "Quickstep input identity unavailable; stock input retained", unavailable);
        }
        client.interactive(interactive);
        HomeTransitionController windows = new HomeTransitionController(context, main, client);
        client.windowController(windows);
        client.inputSession(interactive.input);
        client.recentsAvailable(interactive::available);
        StandaloneQuickstep provider;
        ConfiguredQuickstep configured = null;
        try {
            if (ConfiguredQuickstep.installed(context)) {
                configured = new ConfiguredQuickstep(context, loader, main, client, interactive, overview);
                configured.start(); provider = null;
            } else {
                provider = new StandaloneQuickstep(context, loader, main, client, interactive, overview);
                provider.start();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            provider = null;
            Log.w("IoncherHook", "Standalone input unavailable; stock relay retained", unavailable);
        }
        StandaloneQuickstep standalone = provider;
        ConfiguredQuickstep configuredProvider = configured;
        client.onClientDeath(() -> {
            interactive.clientDied(); windows.clientDied();
            if (standalone != null) standalone.clientDied();
            if (configuredProvider != null) configuredProvider.clientDied();
        });
        client.start();
        worker.post(() -> {
            try {
                var starts = HookDiscovery.discover(context, loader);
                if (starts.isEmpty()) {
                    Log.w("IoncherHook", "Unknown/ambiguous Shell layout; no transition hook");
                    return;
                }
                Method start = starts.get(0);
                Class<?> infoType = start.getParameterTypes()[1];
                Method getType = infoType.getMethod("getType");
                Method getChanges = infoType.getMethod("getChanges");
                Class<?> handlerType = Class.forName(
                    "com.android.wm.shell.transition.Transitions$TransitionHandler", false, loader);
                Class<?> callbackType = start.getParameterTypes()[start.getParameterCount() - 1];
                // Resolve both lifecycle contracts BEFORE any start hook can claim ownership.
                Method consumed = handlerType.getMethod("onTransitionConsumed", android.os.IBinder.class,
                    boolean.class, android.view.SurfaceControl.Transaction.class);
                Method merge = java.util.Arrays.stream(handlerType.getMethods())
                    .filter(m -> m.getName().equals("mergeAnimation") &&
                        m.getParameterCount() >= 5 &&
                        m.getParameterTypes()[m.getParameterCount() - 2] == android.os.IBinder.class &&
                        m.getParameterTypes()[m.getParameterCount() - 1] == callbackType)
                    .findFirst().orElseThrow();
                try {
                    var lifecycle = new MergedTransitionAccess(Class.forName(
                        "com.android.wm.shell.transition.Transitions", false, loader));
                    runtime.before(lifecycle.merged, (receiver, args) -> {
                        try { windows.mergedFinish(lifecycle.token(args[1]), lifecycle.finish(args[1])); }
                        catch (ReflectiveOperationException | RuntimeException error) {
                            windows.clientDied();
                            Log.w("IoncherHook", "Merge lifecycle unavailable; draining owned windows", error);
                        }
                        return HookRuntime.Decision.PROCEED;
                    });
                    windows.mergeLifecycleReady();
                } catch (ReflectiveOperationException unavailable) {
                    Log.w("IoncherHook", "Unknown merge lifecycle; incoming merges retain Shell", unavailable);
                }
                // Default interface methods may be inherited or overridden by the actual handler.
                for (Class<?> owner : starts.stream().map(Method::getDeclaringClass).distinct().toList()) {
                    Method ownConsumed = owner.getMethod(consumed.getName(), consumed.getParameterTypes());
                    Method ownMerge = owner.getMethod(merge.getName(), merge.getParameterTypes());
                    runtime.before(ownConsumed, (receiver, args) -> {
                        windows.consumed((android.os.IBinder) args[0],
                            (Boolean) args[1], (android.view.SurfaceControl.Transaction) args[2]);
                        return HookRuntime.Decision.PROCEED;
                    });
                    runtime.before(ownMerge, (receiver, args) -> {
                        var incoming = interactive.pendingGesture((android.os.IBinder) args[0]);
                        if (incoming != null) {
                            try { windows.yieldToGesture(args[1], (android.os.IBinder) args[args.length - 2], incoming); }
                            catch (RuntimeException | LinkageError unavailable) {
                                Log.w("IoncherHook", "Parallel HOME pose unavailable; Shell retains the request", unavailable);
                            }
                            return HookRuntime.Decision.PROCEED;
                        }
                        return windows.tryMerge(receiver, args) ? HookRuntime.Decision.returned(null) :
                            HookRuntime.Decision.PROCEED;
                    });
                }
                for (Method candidate : starts) runtime.before(candidate, (receiver, args) ->
                    windows.tryStart(receiver, args) ? HookRuntime.Decision.returned(true) :
                        HookRuntime.Decision.PROCEED);
                windows.ready();
                for (Method candidate : starts) runtime.afterSuccess(candidate, (receiver, args) -> {
                    try {
                        Object info = args[1];
                        int type = (Integer) getType.invoke(info);
                        int changes = ((java.util.List<?>) getChanges.invoke(info)).size();
                        client.observed(type, changes);
                    } catch (Throwable error) {
                        // Observation cannot affect stock animation, including its exceptions.
                    }
                });
                Log.i("IoncherHook", "Window adapter installed; recents requires protocol " +
                    Protocol.VERSION + " client opt-in");
            } catch (Throwable error) {
                Log.e("IoncherHook", "Discovery failed; stock transitions retained", error);
            }
        });
    }
}
