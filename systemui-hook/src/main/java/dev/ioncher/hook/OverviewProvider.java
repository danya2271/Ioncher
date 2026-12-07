package dev.ioncher.hook;

import android.os.Build;
import android.os.Handler;
import android.os.IInterface;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** In-process typed Quickstep endpoint. Runtime interfaces preserve each ROM's actual AIDL ABI. */
final class OverviewProvider {
    private volatile Object service;
    private Field proxyField;
    private Method reconnect;
    private Object original, replacement;
    private volatile Runnable rollback = () -> {};
    private volatile boolean owning;
    private volatile boolean reserved;
    private volatile boolean accepting;
    private Handler main;
    private InteractiveRecents recents;
    private boolean strippedContract;
    void install(HookRuntime runtime, ClassLoader loader) {
        try {
            Class<?> type = serviceType(loader, Build.VERSION.SDK_INT);
            proxyField = PrivateAccess.field(type, Build.VERSION.SDK_INT >= 36 ? "mLauncherProxy" : "mOverviewProxy");
            try { validate(proxyField.getType(), Build.VERSION.SDK_INT); }
            catch (NoSuchMethodException optimized) {
                // R8 can remove every AIDL declaration and cast the field directly to Stub.Proxy.
                // In that layout retain the Binder and route commands through the Recents facade.
                Class<?> endpoint = proxyField.getType();
                if (!endpoint.isInterface() || !IInterface.class.isAssignableFrom(endpoint)) throw optimized;
                for (Method method : endpoint.getDeclaredMethods())
                    if (!method.getName().equals("asBinder")) throw optimized;
                strippedContract = true;
            }
            reconnect = type.getMethod("startConnectionToCurrentUser");
            Method connect = PrivateAccess.method(type, "internalConnectToCurrentUser", String.class);
            Method disconnect = PrivateAccess.method(type, "disconnectFromLauncherService", String.class);
            runtime.before(connect, (object, args) -> {
                service = object;
                if (!reserved) return HookRuntime.Decision.PROCEED;
                rollback.run();
                return HookRuntime.Decision.returned(null);
            });
            runtime.before(disconnect, (object, args) -> {
                if (object != service || !reserved) return HookRuntime.Decision.PROCEED;
                rollback.run();
                return HookRuntime.Decision.returned(null);
            });
            try {
                runtime.before(type.getMethod("getProxy"), (object, args) -> {
                    service = object;
                    return HookRuntime.Decision.PROCEED;
                });
            } catch (NoSuchMethodException optimized) { /* Captured through connect or initialization. */ }
            Class<?> facade = Class.forName("com.android.systemui.recents.Recents", false, loader);
            runtime.before(facade.getMethod("toggleRecentApps"), (object, args) -> {
                if (!owning) return HookRuntime.Decision.PROCEED;
                main.post(() -> { if (accepting) recents.showOverview(true); });
                return HookRuntime.Decision.returned(null);
            });
            runtime.before(facade.getMethod("showRecentApps", boolean.class), (object, args) -> {
                if (!owning) return HookRuntime.Decision.PROCEED;
                main.post(() -> { if (accepting) recents.showOverview(false); });
                return HookRuntime.Decision.returned(null);
            });
            runtime.before(facade.getMethod("hideRecentApps", boolean.class, boolean.class), (object, args) -> {
                if (!owning) return HookRuntime.Decision.PROCEED;
                boolean home = (Boolean) args[1];
                main.post(() -> { if (accepting) recents.hideOverview(home); });
                return HookRuntime.Decision.returned(null);
            });
        } catch (ReflectiveOperationException | RuntimeException error) {
            proxyField = null;
            Log.w("IoncherHook", "Unknown SystemUI overview contract; stock retained", error);
        }
    }
    static Class<?> serviceType(ClassLoader loader, int sdk) throws ClassNotFoundException {
        if (sdk < 36) return Class.forName("com.android.systemui.recents.OverviewProxyService", false, loader);
        try { return Class.forName("com.android.systemui.LauncherProxyService", false, loader); }
        catch (ClassNotFoundException otherLayout) {
            return Class.forName("com.android.systemui.recents.LauncherProxyService", false, loader);
        }
    }
    static void validate(Class<?> type, int sdk) throws ReflectiveOperationException {
        if (!type.isInterface() || !IInterface.class.isAssignableFrom(type))
            throw new NoSuchMethodException("Typed overview interface required");
        type.getMethod("onOverviewToggle");
        type.getMethod("onOverviewShown", boolean.class);
        type.getMethod("onOverviewHidden", boolean.class, boolean.class);
        if (sdk == 34) type.getMethod("onSystemUiStateChanged", int.class);
        else if (sdk == 35) type.getMethod("onSystemUiStateChanged", long.class);
        else if (sdk == 36 || sdk == 37) {
            type.getMethod("onSystemUiStateChanged", long.class, int.class);
            Class<?> callback = Class.forName("android.os.IRemoteCallback", false, type.getClassLoader());
            type.getMethod("onUnbind", callback);
        } else throw new NoSuchMethodException("Unsupported overview version");
    }
    void configure(Handler main, InteractiveRecents recents, Runnable rollback) {
        this.main = main; this.recents = recents; this.rollback = rollback;
    }
    void captureInitialized(ClassLoader loader) {
        if (proxyField == null || service != null) return;
        try {
            Class<?> dependency = Class.forName("com.android.systemui.Dependency", false, loader);
            service = dependency.getMethod("get", Class.class).invoke(null, proxyField.getDeclaringClass());
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            Log.i("IoncherHook", "Overview instance awaits SystemUI connection");
        }
    }
    boolean ready() {
        try { return proxyField != null && service != null && proxyField.get(service) != null; }
        catch (IllegalAccessException error) { return false; }
    }
    boolean primaryUser() {
        try {
            Object tracker = PrivateAccess.get(service, "mUserTracker");
            Method currentUser = PrivateAccess.method(tracker.getClass(), "getUserId");
            return (Integer) currentUser.invoke(tracker) == 0;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }
    Object service() { return service; }
    void configured(boolean enabled) {
        if (reserved || replacement != null) throw new IllegalStateException("Another overview owner active");
        owning = accepting = enabled;
    }
    void activate() throws ReflectiveOperationException {
        if (owning || !ready()) throw new IllegalStateException("Overview not ready");
        original = proxyField.get(service);
        if (strippedContract) { owning = accepting = true; return; }
        Object stockEndpoint = original;
        Class<?> type = proxyField.getType();
        replacement = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "toString": return "IoncherQuickstepProvider";
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "onOverviewToggle": main.post(() -> { if (accepting) recents.showOverview(true); }); return null;
                case "onOverviewShown": main.post(() -> { if (accepting) recents.showOverview(false); }); return null;
                case "onOverviewHidden": main.post(() -> { if (accepting) recents.hideOverview((Boolean) args[1]); }); return null;
                default:
                    // Preserve assistant, taskbar, flags and stock Binder death identity. No surface
                    // handles are retained or sent to a new process by this local endpoint.
                    try { return method.invoke(stockEndpoint, args); }
                    catch (InvocationTargetException error) { throw error.getCause(); }
            }
        });
        proxyField.set(service, replacement);
        owning = accepting = true;
    }
    void reserve() { reserved = true; }
    void pause() { accepting = false; }
    void release() throws ReflectiveOperationException {
        accepting = false;
        if (!owning) { reserved = false; return; }
        if (!strippedContract) {
            if (proxyField.get(service) != replacement) throw new IllegalStateException("Overview owner changed");
            proxyField.set(service, original);
        }
        owning = false; reserved = false; replacement = null; original = null;
    }
    void reconnect() {
        if (service == null || reconnect == null) return;
        try { reconnect.invoke(service); }
        catch (ReflectiveOperationException | RuntimeException error) { Log.e("IoncherHook", "Stock reconnect failed", error); }
    }
}
