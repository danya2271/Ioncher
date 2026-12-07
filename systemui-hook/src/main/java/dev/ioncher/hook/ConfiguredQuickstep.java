package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import dev.ioncher.bridge.IConfiguredProvider;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Configured provider path: ordinary OS unbind replaces stock's teardown hook. */
final class ConfiguredQuickstep implements ServiceConnection, ConfiguredEndpoint.Events {
    static final String PACKAGE = "dev.ioncher.quickstep";
    private static final ComponentName OWN = new ComponentName(PACKAGE, PACKAGE + ".RecentsActivity");
    private static final ComponentName FALLBACK = new ComponentName("com.android.launcher3", "com.android.quickstep.RecentsActivity");
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final InteractiveRecents recents;
    private final OverviewProvider overview;
    private final ProviderInput input;
    private final HistoryOverview history;
    private final Binder lifetime = new Binder();
    private final IBinder endpoint;
    private IConfiguredProvider control;
    private ComponentName stock;
    private Field component, intent, enabled;
    private Method reconnect, disconnect;
    private boolean attached, redirected, initialized, draining, connecting, proofPending, heartbeatPending;
    private final ProviderRecovery recovery = new ProviderRecovery();
    private volatile boolean active;
    private volatile long generation;
    private long connectionGeneration;
    private long deadline, nextCheck;
    private String startupGate = "idle";
    private IBinder pendingUnbind;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!main.postDelayed(this, 100)) { rollback(); return; }
            long now = SystemClock.uptimeMillis();
            if (now < nextCheck) return;
            nextCheck = now + 500;
            publishHeartbeat();
            try {
                boolean allowed = eligible();
                recovery.eligibility(allowed);
                if (active) {
                    history.checkForeground();
                    if (!allowed || control == null || !control.asBinder().isBinderAlive()) rollback();
                } else if (redirected && !draining) {
                    if (!allowed) rollback();
                    else if (now >= deadline) {
                        Log.w("IoncherHook", "Configured Quickstep connection timed out at " + startupGate +
                            "; retry after stock restore");
                        recovery.retry(now); rollback();
                    }
                    else if (initialized && !proofPending) {
                        boolean stopped = stockServiceStopped();
                        startupGate = stopped ? "input-disposal-proof" : "stock-service";
                        if (stopped) proveReleased();
                    }
                } else if (!draining && recovery.ready(now) && overview.service() != null) {
                    if (attached) redirect();
                    else if (!connecting) bind();
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                recovery.retry(now); Log.e("IoncherHook", "Configured Quickstep refused; restoring original provider", error);
                rollback();
            }
        }
    };
    static boolean installed(Context context) {
        try {
            var pm = context.getPackageManager();
            return (pm.getApplicationInfo(PACKAGE, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0 &&
                pm.checkSignatures(PACKAGE, "dev.ioncher.hook") == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException absent) { return false; }
    }
    ConfiguredQuickstep(Context context, ClassLoader loader, Handler main, BridgeClient client,
            InteractiveRecents recents, OverviewProvider overview) throws ReflectiveOperationException {
        this.context = context; this.main = main; this.client = client; this.recents = recents; this.overview = overview;
        Class<?> type = OverviewProvider.serviceType(loader, Build.VERSION.SDK_INT);
        component = PrivateAccess.field(type, "mRecentsComponentName");
        intent = PrivateAccess.field(type, "mQuickStepIntent");
        enabled = PrivateAccess.field(type, "mIsEnabled");
        reconnect = type.getMethod("startConnectionToCurrentUser");
        disconnect = PrivateAccess.method(type, "disconnectFromLauncherService", String.class);
        endpoint = ConfiguredEndpoint.create(Build.VERSION.SDK_INT, this);
        input = new ProviderInput(context, loader, recents, () -> main.post(this::rollback));
        history = new HistoryOverview(context, main, client, () -> active && eligible());
        recents.history(history);
        overview.configure(main, recents, () -> main.post(this::rollback));
        client.overviewAction(() -> { if (active) recents.showOverview(false); });
    }
    void start() { main.post(tick); }
    void clientDied() { main.post(this::rollback); }
    private void publishHeartbeat() {
        IConfiguredProvider target = control;
        if (!attached || target == null || heartbeatPending) return;
        heartbeatPending = true;
        boolean own = active;
        long expected = generation, connection = connectionGeneration;
        client.worker(() -> {
            try { target.heartbeat(lifetime, own, SystemClock.uptimeMillis()); }
            catch (android.os.RemoteException | RuntimeException error) { main.post(() -> {
                if (control == target && generation == expected && connectionGeneration == connection) {
                    attached = false;
                    recovery.retry(SystemClock.uptimeMillis());
                    rollback(); releaseBinding();
                }
            }); }
            finally { main.post(() -> heartbeatPending = false); }
        });
    }
    private boolean eligible() {
        if (!client.standaloneRequested() || !client.recentsClientReady() || !recents.available()) return false;
        var keyguard = context.getSystemService(android.app.KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked() || !overview.primaryUser()) return false;
        var bounds = context.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        if (bounds.width() >= bounds.height()) return false;
        int mode = context.getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
        if (mode == 0 || context.getResources().getInteger(mode) != 2) return false;
        var home = context.getPackageManager().resolveActivity(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        return home != null && Protocol.LAUNCHER_PACKAGE.equals(home.activityInfo.packageName);
    }
    private void bind() {
        connecting = context.bindService(new Intent().setComponent(
            new ComponentName(PACKAGE, PACKAGE + ".ProviderControlService")), this, Context.BIND_AUTO_CREATE);
        if (!connecting) recovery.retry(SystemClock.uptimeMillis());
    }
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        IConfiguredProvider candidate = IConfiguredProvider.Stub.asInterface(binder);
        control = candidate;
        long connection = ++connectionGeneration;
        client.worker(() -> {
            try {
                boolean ok = candidate.attach(lifetime, endpoint, Build.VERSION.SDK_INT);
                main.post(() -> {
                    if (control != candidate || connection != connectionGeneration) return;
                    attached = ok;
                    if (!ok) { recovery.retry(SystemClock.uptimeMillis()); rollback(); releaseBinding(); }
                });
            } catch (android.os.RemoteException | RuntimeException error) {
                main.post(() -> {
                    if (control != candidate || connection != connectionGeneration) return;
                    recovery.retry(SystemClock.uptimeMillis()); rollback(); releaseBinding();
                });
            }
        });
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        connectionGeneration++; attached = false; control = null;
        recovery.retry(SystemClock.uptimeMillis()); rollback();
    }
    @Override public void onBindingDied(ComponentName name) {
        onServiceDisconnected(name); releaseBinding();
    }
    @Override public void onNullBinding(ComponentName name) {
        onServiceDisconnected(name); releaseBinding();
    }
    private void releaseBinding() {
        connectionGeneration++; attached = false; control = null;
        if (connecting) { context.unbindService(this); connecting = false; }
    }
    private void redirect() throws ReflectiveOperationException {
        Object service = overview.service();
        ComponentName previous = (ComponentName) component.get(service);
        if (stock == null) stock = OWN.equals(previous) ? FALLBACK : previous;
        if (stock == null || OWN.equals(stock)) throw new IllegalStateException("No fallback provider");
        // Change the explicit OS service binding, not just getProxy() or the Recents facade.
        component.set(service, OWN);
        ((Intent) intent.get(service)).setPackage(PACKAGE);
        enabled.setBoolean(service, true);
        redirected = true; initialized = false; generation++;
        startupGate = "endpoint-initialization";
        deadline = SystemClock.uptimeMillis() + 5000;
        reconnect.invoke(service);
        Log.i("IoncherHook", "Configured Quickstep binding redirected to Ioncher");
    }
    private void proveReleased() {
        proofPending = true;
        long expected = generation;
        client.worker(() -> {
            boolean released = false;
            try { released = InputOwnershipProof.stockReleased(); }
            catch (Exception error) { Log.w("IoncherHook", "Input disposal proof unavailable", error); }
            boolean proven = released;
            main.post(() -> {
                proofPending = false;
                if (expected != generation || !redirected || draining || active || !proven) return;
                try {
                    if (initialized && eligible() && stockServiceStopped()) activate();
                } catch (ReflectiveOperationException | RuntimeException error) {
                    recovery.retry(SystemClock.uptimeMillis());
                    Log.e("IoncherHook", "Configured input start failed", error); rollback();
                }
            });
        });
    }
    @SuppressWarnings("deprecation")
    private boolean stockServiceStopped() {
        var services = context.getSystemService(ActivityManager.class).getRunningServices(256);
        // Non-auto-create RecentsActivity bindings can leave a dormant ServiceRecord
        // after onDestroy. It has no service process but still appears in this list.
        // InputDispatcher disposal proof remains mandatory before acquiring channels.
        if (stock == null || services == null || services.size() >= 256) return false;
        return services.stream().noneMatch(info -> stockInputServiceRunning(info, stock));
    }
    static boolean stockInputServiceRunning(ActivityManager.RunningServiceInfo info, ComponentName stock) {
        return info.service != null && info.service.getPackageName().equals(stock.getPackageName()) &&
            info.service.getClassName().endsWith(".TouchInteractionService") &&
            (info.pid != 0 || info.started || info.restarting != 0);
    }
    private void activate() throws ReflectiveOperationException {
        input.start();
        overview.configured(true);
        active = true;
        recovery.connected();
        client.standaloneActive(true); client.publishProviderState(true);
        Log.i("IoncherHook", "Configured Quickstep input active; original service unbound");
    }
    private void rollback() {
        if (draining) return;
        input.pause(); active = false; generation++;
        history.close(); overview.configured(false);
        client.standaloneActive(false); client.publishProviderState(false);
        if (!redirected) { acknowledgeUnbind(); return; }
        draining = true;
        recovery.restoring();
        recents.stopAndDrain(() -> {
            try {
                input.dispose();
                Object service = overview.service();
                disconnect.invoke(service, "Ioncher configured provider rollback");
                component.set(service, stock);
                ((Intent) intent.get(service)).setPackage(stock.getPackageName());
                enabled.setBoolean(service, true);
                redirected = initialized = false;
                acknowledgeUnbind();
                reconnect.invoke(service);
                draining = false;
                recovery.restored();
                Log.i("IoncherHook", "Configured Quickstep original binding restored");
            } catch (ReflectiveOperationException | RuntimeException error) {
                recovery.block();
                Log.e("IoncherHook", "Configured input cleanup unconfirmed; restart SystemUI for recovery", error);
            }
        });
    }
    @Override public void authenticate() {
        try {
            int uid = Binder.getCallingUid();
            if (uid != context.getPackageManager().getPackageUid(PACKAGE, 0))
                throw new SecurityException("Configured Ioncher provider UID required");
        } catch (PackageManager.NameNotFoundException error) { throw new SecurityException(error); }
    }
    @Override public void initialized() {
        long expected = generation;
        main.post(() -> { if (generation == expected && redirected && !draining) initialized = true; });
    }
    @Override public void overview(int action, boolean home) {
        main.post(() -> {
            if (!active) return;
            if (action == 2) recents.hideOverview(home);
            else recents.showOverview(action == 0);
        });
    }
    @Override public void unbind(IBinder reply) {
        main.post(() -> { pendingUnbind = reply; if (!draining) rollback(); });
    }
    private void acknowledgeUnbind() {
        IBinder reply = pendingUnbind; pendingUnbind = null;
        if (reply == null) return;
        client.worker(() -> {
            try {
                Class<?> stub = Class.forName("android.os.IRemoteCallback$Stub");
                Object callback = stub.getMethod("asInterface", IBinder.class).invoke(null, reply);
                Class.forName("android.os.IRemoteCallback").getMethod("sendResult", Bundle.class).invoke(callback, new Object[]{null});
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Provider unbind acknowledgement failed", error);
            }
        });
    }
}
