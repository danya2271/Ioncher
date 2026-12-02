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
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean applicationHook = new AtomicBoolean();

    SystemUiHooks(HookRuntime runtime) { this.runtime = runtime; }

    void install(String packageName, String applicationClass, ClassLoader loader) {
        if (!Protocol.SYSTEM_UI_PACKAGE.equals(packageName) ||
            Build.VERSION.SDK_INT < 34 || Build.VERSION.SDK_INT > 37 ||
            !applicationHook.compareAndSet(false, true)) return;
        try {
            if (applicationClass == null) throw new ClassNotFoundException("No SystemUI Application class");
            Class<?> app = Class.forName(applicationClass, false, loader);
            recents.install(runtime, loader);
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
        recents.captureInitialized(context, loader);
        BridgeClient client = new BridgeClient(context, main, worker, "API " + Build.VERSION.SDK_INT);
        InteractiveRecents interactive = new InteractiveRecents(context, main, client, recents);
        interactive.install(loader);
        client.recentsAvailable(interactive::available);
        client.onClientDeath(interactive::clientDied);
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
                HomeTransitionController home = new HomeTransitionController(context, main, client);
                client.onClientDeath(() -> { interactive.clientDied(); home.clientDied(); });
                try {
                    Class<?> handler = start.getDeclaringClass();
                    var merges = java.util.Arrays.stream(handler.getDeclaredMethods())
                        .filter(m -> m.getName().equals("mergeAnimation") &&
                            (m.getParameterCount() == 5 || m.getParameterCount() == 6))
                        .toList();
                    // Android 14 inherits this default method from TransitionHandler.
                    Method consumed = handler.getMethod("onTransitionConsumed",
                        android.os.IBinder.class, boolean.class, android.view.SurfaceControl.Transaction.class);
                    if (merges.isEmpty()) throw new NoSuchMethodException("No merge handler");
                    for (Method merge : merges) runtime.before(merge, (receiver, args) -> {
                        try {
                            home.merged((android.os.IBinder) args[merge.getParameterCount() - 2]);
                        } catch (Throwable error) { Log.w("IoncherHook", "Merge cancellation failed", error); }
                        return HookRuntime.Decision.PROCEED;
                    });
                    runtime.before(consumed, (receiver, args) -> {
                        try {
                            // An inherited interface hook can also run for unrelated handlers.
                            if (handler.isInstance(receiver))
                                home.consumed((android.os.IBinder) args[0]);
                        }
                        catch (Throwable error) { Log.w("IoncherHook", "Consume cancellation failed", error); }
                        return HookRuntime.Decision.PROCEED;
                    });
                    home.ready();
                } catch (Throwable unavailable) {
                    Log.w("IoncherHook", "HOME ownership disabled: lifecycle contract unknown", unavailable);
                }
                for (Method candidate : starts) runtime.before(candidate, (receiver, args) -> {
                    try {
                        Object info = args[1];
                        int type = (Integer) getType.invoke(info);
                        int changes = ((java.util.List<?>) getChanges.invoke(info)).size();
                        client.observed(type, changes);
                    } catch (Throwable error) {
                        // Observation cannot affect stock animation, including its exceptions.
                    }
                    try {
                        if (home.tryStart(receiver, args)) return HookRuntime.Decision.returned(true);
                    } catch (Throwable error) {
                        Log.w("IoncherHook", "HOME interception failed open", error);
                    }
                    return HookRuntime.Decision.PROCEED;
                });
                Log.i("IoncherHook", "Observation installed; HOME requires explicit client opt-in");
            } catch (Throwable error) {
                Log.e("IoncherHook", "Discovery failed; stock transitions retained", error);
            }
        });
    }
}
