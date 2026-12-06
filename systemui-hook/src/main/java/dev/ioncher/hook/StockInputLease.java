package dev.ioncher.hook;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import dev.ioncher.bridge.IQuickstepAck;
import dev.ioncher.bridge.IQuickstepControl;
import dev.ioncher.bridge.IQuickstepRelay;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Teardown-only stock adapter: no gesture samples are processed here after handoff. */
final class StockInputLease implements ServiceConnection {
    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler worker;
    private Context context;
    private Object service;
    private Field monitor, receiver, consumer, manager, displays;
    private Method dispose, initialize, unregister, register, registered, running, displayManager;
    private boolean suspended, restoring, bound;
    private long generation;
    private IBinder lifetime;
    private IBinder lastOwner;
    private IBinder.DeathRecipient death;
    private final IQuickstepControl control = new IQuickstepControl.Stub() {
        @Override public void suspendInput(long id, IBinder owner, IQuickstepAck reply) {
            authenticate();
            if (id <= 0 || owner == null || reply == null) throw new IllegalArgumentException("Invalid lease");
            main.post(() -> {
                boolean success = false;
                try {
                    success = suspendLocal(id, owner);
                    acknowledge(reply, id, success);
                }
                catch (ReflectiveOperationException | RemoteException | RuntimeException error) {
                    // Partial teardown is UNKNOWN, not "stock retained". Do not send a negative
                    // acknowledgement that would let SystemUI reconnect over surviving channels.
                    Log.e("IoncherHook", "Stock input suspension not confirmed", error);
                }
            });
        }
        @Override public void resumeInput(long id, IQuickstepAck reply) {
            authenticate();
            if (id <= 0 || reply == null) throw new IllegalArgumentException("Invalid lease");
            main.post(() -> {
                boolean success = false;
                try { success = resumeLocal(id); }
                catch (ReflectiveOperationException | RuntimeException error) {
                    Log.e("IoncherHook", "Stock input restoration not confirmed", error);
                }
                acknowledge(reply, id, success);
            });
        }
    };
    void install(HookRuntime runtime, ClassLoader loader) {
        try {
            Class<?> type = Class.forName("com.android.quickstep.TouchInteractionService", false, loader);
            monitor = PrivateAccess.field(type, "mInputMonitorCompat");
            receiver = PrivateAccess.field(type, "mInputEventReceiver");
            consumer = PrivateAccess.field(type, "mInputConsumer");
            try { manager = PrivateAccess.field(type, "mTaskAnimationManager"); }
            catch (NoSuchFieldException modern) {
                displays = PrivateAccess.field(type, "mRecentsDisplayModel");
                displayManager = displays.getType().getMethod("getTaskAnimationManager", int.class);
            }
            Class<?> managerType = manager == null ? displayManager.getReturnType() : manager.getType();
            running = managerType.getMethod("isRecentsAnimationRunning");
            dispose = PrivateAccess.method(type, "disposeEventHandlers", String.class);
            initialize = PrivateAccess.method(type, "initInputMonitor", String.class);
            unregister = consumer.getType().getMethod("unregisterInputConsumer");
            register = consumer.getType().getMethod("registerInputConsumer");
            registered = consumer.getType().getMethod("isRegistered");
            runtime.before(initialize, (object, args) -> suspended && !restoring && object == service
                ? HookRuntime.Decision.returned(null) : HookRuntime.Decision.PROCEED);
            runtime.before(register, (object, args) -> {
                try {
                    if (suspended && !restoring && service != null && object == consumer.get(service))
                        return HookRuntime.Decision.returned(null);
                } catch (IllegalAccessException error) { Log.e("IoncherHook", "Lease registration check failed", error); }
                return HookRuntime.Decision.PROCEED;
            });
            runtime.afterSuccess(type.getMethod("onCreate"), (object, args) -> {
                service = object; context = (Context) object;
                HandlerThread thread = new HandlerThread("IoncherStockLease");
                thread.start(); worker = new Handler(thread.getLooper());
                bind();
            });
            runtime.afterSuccess(type.getMethod("onDestroy"), (object, args) -> {
                if (object != service) return;
                main.removeCallbacksAndMessages(null);
                if (bound) { context.unbindService(this); bound = false; }
                clearDeath(); service = null;
                if (worker != null) worker.getLooper().quitSafely();
            });
            Log.i("IoncherHook", "Stock input disposal/restore contract installed");
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w("IoncherHook", "No verified stock disposal contract; stock retained", error);
        }
    }
    private boolean suspendLocal(long id, IBinder owner) throws ReflectiveOperationException, RemoteException {
        if (service == null || suspended || !owner.isBinderAlive() ||
            (owner.equals(lastOwner) && id <= generation)) return false;
        Object taskManager = manager == null ? displayManager.invoke(displays.get(service), 0) : manager.get(service);
        Object input = consumer.get(service);
        // A16 multi-display ownership is a different contract: don't mistake null legacy fields for disposal.
        try {
            if (PrivateAccess.get(service, "mInputMonitorDisplayModel") != null) return false;
        } catch (NoSuchFieldException legacy) { /* A14/15 use a single monitor. */ }
        if (taskManager == null || input == null || (Boolean) running.invoke(taskManager) ||
            monitor.get(service) == null || receiver.get(service) == null) return false;
        generation = id; lifetime = owner; lastOwner = owner;
        death = () -> main.post(() -> {
            try { resumeLocal(id); }
            catch (ReflectiveOperationException | RuntimeException error) {
                Log.e("IoncherHook", "SystemUI death input recovery failed", error);
            }
        });
        owner.linkToDeath(death, 0);
        suspended = true; // Block recreation before disposing either channel.
        dispose.invoke(service, "Ioncher verified input handoff");
        unregister.invoke(input);
        if (monitor.get(service) != null || receiver.get(service) != null || (Boolean) registered.invoke(input))
            throw new IllegalStateException("Stock disposal incomplete");
        return true;
    }
    private boolean resumeLocal(long id) throws ReflectiveOperationException {
        if (!suspended || id != generation || service == null) return false;
        // Only SystemUI after its drain/dispose ack (or SystemUI process death) can reach this.
        restoring = true;
        try {
            initialize.invoke(service, "Ioncher input lease released");
            register.invoke(consumer.get(service));
        } finally { restoring = false; }
        boolean restored = monitor.get(service) != null && receiver.get(service) != null &&
            (Boolean) registered.invoke(consumer.get(service));
        if (restored) { suspended = false; clearDeath(); }
        return restored;
    }
    private void clearDeath() {
        if (lifetime != null && death != null) lifetime.unlinkToDeath(death, 0);
        lifetime = null; death = null;
    }
    private void authenticate() {
        if (context == null) throw new SecurityException("Stock lease not initialized");
        var pm = context.getPackageManager();
        try {
            if (Binder.getCallingUid() != pm.getPackageUid(Protocol.SYSTEM_UI_PACKAGE, 0) ||
                pm.checkSignatures("android", Protocol.SYSTEM_UI_PACKAGE) != PackageManager.SIGNATURE_MATCH)
                throw new SecurityException("Platform-signed SystemUI required");
        } catch (PackageManager.NameNotFoundException error) { throw new SecurityException(error); }
    }
    private void acknowledge(IQuickstepAck reply, long id, boolean success) {
        if (worker != null) worker.post(() -> {
            try { reply.completed(id, success); }
            catch (RemoteException | RuntimeException error) { Log.w("IoncherHook", "Lease acknowledgement lost", error); }
        });
    }
    private void bind() {
        if (service == null || bound) return;
        try {
            if (context.getPackageManager().checkSignatures("dev.ioncher.hook", Protocol.LAUNCHER_PACKAGE)
                == PackageManager.SIGNATURE_MATCH) {
                bound = context.bindService(new Intent().setComponent(new ComponentName(
                    Protocol.LAUNCHER_PACKAGE, Protocol.INPUT_SERVICE_CLASS)), this, Context.BIND_AUTO_CREATE);
            }
        } catch (RuntimeException error) { Log.w("IoncherHook", "Stock lease relay unavailable", error); }
        if (!bound) main.postDelayed(this::bind, 5000);
    }
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        worker.post(() -> {
            try {
                IQuickstepRelay relay = IQuickstepRelay.Stub.asInterface(binder);
                if (relay.getProtocolVersion() == Protocol.VERSION) relay.attachControl(control);
            } catch (RemoteException | RuntimeException error) { Log.w("IoncherHook", "Lease attach failed", error); }
        });
    }
    @Override public void onServiceDisconnected(ComponentName name) { /* SystemUI lifetime owns restoration. */ }
    @Override public void onBindingDied(ComponentName name) {
        if (bound) { context.unbindService(this); bound = false; }
        main.postDelayed(this::bind, 1000);
    }
    @Override public void onNullBinding(ComponentName name) { onBindingDied(name); }
}
