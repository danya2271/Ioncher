package dev.ioncher.hook;

import android.app.Application;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import dev.ioncher.bridge.Protocol;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

public final class IoncherModule extends XposedModule {
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean applicationHook = new AtomicBoolean();

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!Protocol.SYSTEM_UI_PACKAGE.equals(param.getPackageName()) ||
            Build.VERSION.SDK_INT > 37 ||
            !applicationHook.compareAndSet(false, true)) return;
        try {
            String appClass = param.getApplicationInfo().className;
            if (appClass == null) throw new ClassNotFoundException("No SystemUI Application class");
            Class<?> app = Class.forName(appClass, false, param.getClassLoader());
            Method onCreate = app.getMethod("onCreate");
            hook(onCreate).intercept(chain -> {
                // The stock exception and return value must pass through untouched.
                Object result = chain.proceed();
                try {
                    if (chain.getThisObject() instanceof Application context &&
                        installed.compareAndSet(false, true)) initialize(context, param.getClassLoader());
                } catch (Throwable error) {
                    log(Log.ERROR, "IoncherHook", "Adapter disabled; stock SystemUI retained", error);
                }
                return result;
            });
        } catch (Throwable error) {
            log(Log.ERROR, "IoncherHook", "Application hook unavailable; fail open", error);
        }
    }
    private void initialize(Application context, ClassLoader loader) {
        HandlerThread thread = new HandlerThread("IoncherDiscovery");
        thread.start();
        Handler worker = new Handler(thread.getLooper());
        Handler main = new Handler(Looper.getMainLooper());
        worker.post(() -> {
            try {
                var starts = HookDiscovery.discover(context, loader);
                if (starts.isEmpty()) {
                    log(Log.WARN, "IoncherHook", "Unknown/ambiguous Shell layout; no transition hook");
                    thread.quitSafely();
                    return;
                }
                Method start = starts.get(0);
                Class<?> infoType = start.getParameterTypes()[1];
                Method getType = infoType.getMethod("getType");
                Method getChanges = infoType.getMethod("getChanges");
                BridgeClient client = new BridgeClient(context, main, worker,
                    "API " + Build.VERSION.SDK_INT + " / " + start.getDeclaringClass().getSimpleName());
                HomeTransitionController home = new HomeTransitionController(context, main, client);
                client.onClientDeath(home::clientDied);
                try {
                    Class<?> handler = start.getDeclaringClass();
                    var merges = java.util.Arrays.stream(handler.getDeclaredMethods())
                        .filter(m -> m.getName().equals("mergeAnimation") &&
                            (m.getParameterCount() == 5 || m.getParameterCount() == 6))
                        .toList();
                    Method consumed = java.util.Arrays.stream(handler.getDeclaredMethods())
                        .filter(m -> m.getName().equals("onTransitionConsumed") && m.getParameterCount() == 3)
                        .findFirst().orElseThrow();
                    if (merges.isEmpty()) throw new NoSuchMethodException("No merge handler");
                    for (Method merge : merges) hook(merge).intercept(chain -> {
                        try {
                            home.merged((android.os.IBinder) chain.getArg(merge.getParameterCount() - 2));
                        } catch (Throwable error) { log(Log.WARN, "IoncherHook", "Merge cancellation failed", error); }
                        return chain.proceed();
                    });
                    hook(consumed).intercept(chain -> {
                        try { home.consumed((android.os.IBinder) chain.getArg(0)); }
                        catch (Throwable error) { log(Log.WARN, "IoncherHook", "Consume cancellation failed", error); }
                        return chain.proceed();
                    });
                    home.ready();
                } catch (Throwable unavailable) {
                    log(Log.WARN, "IoncherHook", "HOME ownership disabled: lifecycle contract unknown", unavailable);
                }
                for (Method candidate : starts) hook(candidate).intercept(chain -> {
                    try {
                        Object info = chain.getArg(1);
                        int type = (Integer) getType.invoke(info);
                        int changes = ((java.util.List<?>) getChanges.invoke(info)).size();
                        client.observed(type, changes);
                    } catch (Throwable error) {
                        // Observation cannot affect stock animation, including its exceptions.
                    }
                    try {
                        if (home.tryStart(chain.getThisObject(), chain.getArgs().toArray())) return true;
                    } catch (Throwable error) {
                        log(Log.WARN, "IoncherHook", "HOME interception failed open", error);
                    }
                    return chain.proceed();
                });
                client.start();
                log(Log.INFO, "IoncherHook", "Observation installed; HOME requires explicit client opt-in");
            } catch (Throwable error) {
                log(Log.ERROR, "IoncherHook", "Discovery failed; stock transitions retained", error);
                thread.quitSafely();
            }
        });
    }
}
