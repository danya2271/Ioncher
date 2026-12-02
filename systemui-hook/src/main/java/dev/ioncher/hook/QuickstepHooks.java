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
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import dev.ioncher.bridge.IQuickstepInput;
import dev.ioncher.bridge.IQuickstepRelay;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.RecentsGesture;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** One input owner: the existing Quickstep swipe-up monitor, never a second monitor. */
final class QuickstepHooks implements ServiceConnection {
    private final HookRuntime hooks;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler worker;
    private Context context;
    private volatile IQuickstepInput input;
    private IBinder.DeathRecipient death;
    private boolean bound;
    private Method complete, pilfer, displayId, cleanup, stockAnimationRunning;
    private Field monitor, taskAnimationManager;
    private Object consumer;
    private IQuickstepInput owner;
    private final Binder lifetime = new Binder();
    private long gestureId;
    private IQuickstepInput overviewOwner;
    private long overviewId;
    private boolean captured, aborted;
    private final RecentsGesture gesture = new RecentsGesture();
    private final Runnable timeout = () -> abandon(true);

    QuickstepHooks(HookRuntime hooks) { this.hooks = hooks; }

    void install(ClassLoader loader) {
        try {
            Class<?> service = Class.forName("com.android.quickstep.TouchInteractionService", false, loader);
            Class<?> other = Class.forName(
                "com.android.quickstep.inputconsumers.OtherActivityInputConsumer", false, loader);
            Method motion = other.getDeclaredMethod("onMotionEvent", MotionEvent.class);
            complete = other.getDeclaredMethod("onInteractionGestureFinished");
            complete.setAccessible(true);
            cleanup = other.getDeclaredMethod("cleanupAfterGesture");
            cleanup.setAccessible(true);
            displayId = android.view.InputEvent.class.getMethod("getDisplayId");
            taskAnimationManager = other.getDeclaredField("mTaskAnimationManager");
            taskAnimationManager.setAccessible(true);
            stockAnimationRunning = taskAnimationManager.getType().getMethod("isRecentsAnimationRunning");
            monitor = other.getDeclaredField("mInputMonitorCompat");
            monitor.setAccessible(true);
            pilfer = monitor.getType().getMethod("pilferPointers");
            Method switched = other.getDeclaredMethod("onConsumerAboutToBeSwitched");
            Method created = service.getMethod("onCreate"), destroyed = service.getMethod("onDestroy");
            Class<?> recentsReceiver = Class.forName(
                "com.android.systemui.shared.system.InputConsumerController$InputEventReceiver", false, loader);
            Method recentsInput = recentsReceiver.getDeclaredMethod("onInputEvent", android.view.InputEvent.class);
            hooks.before(recentsInput, (receiver, args) -> {
                if (overviewOwner != null && args[0] instanceof MotionEvent event) {
                    try {
                        if (event.getPointerCount() == 1 && (Integer) displayId.invoke(event) == 0)
                            overviewOwner.overviewInput(overviewId, event.getActionMasked(), event.getX(),
                                event.getY(), event.getDownTime(), event.getEventTime());
                    } catch (ReflectiveOperationException | RemoteException | RuntimeException error) {
                        overviewOwner = null;
                        Log.w("IoncherHook", "Overview input relay unavailable", error);
                    }
                }
                // Original receiver always acknowledges input through its own finally block.
                return HookRuntime.Decision.PROCEED;
            });
            hooks.before(motion, (receiver, args) -> motion(receiver, (MotionEvent) args[0]));
            hooks.before(switched, (receiver, args) -> {
                if (consumer == receiver) abandon(false);
                return HookRuntime.Decision.PROCEED;
            });
            hooks.afterSuccess(created, (receiver, args) -> {
                try {
                    context = (Context) receiver;
                    HandlerThread thread = new HandlerThread("IoncherInputRelay");
                    thread.start();
                    worker = new Handler(thread.getLooper());
                    bind();
                } catch (RuntimeException error) {
                    Log.w("IoncherHook", "Quickstep relay unavailable; stock retained", error);
                }
            });
            hooks.before(destroyed, (receiver, args) -> {
                abandon(true);
                input = null;
                overviewOwner = null;
                if (bound) { context.unbindService(this); bound = false; }
                main.removeCallbacksAndMessages(null);
                if (worker != null) worker.getLooper().quitSafely();
                return HookRuntime.Decision.PROCEED;
            });
            Log.i("IoncherHook", "Quickstep input contract installed; stock until relay admission");
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w("IoncherHook", "Unknown Quickstep input contract; stock retained", error);
        }
    }

    private HookRuntime.Decision motion(Object receiver, MotionEvent event) {
        boolean owned = consumer == receiver;
        try {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !owned) {
                IQuickstepInput target = input;
                if (consumer != null || target == null || context == null ||
                    !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) ||
                    event.getPointerCount() != 1 || (Integer) displayId.invoke(event) != 0)
                    return HookRuntime.Decision.PROCEED;
                // Read the pilfer capability before requesting ownership.
                if (monitor.get(receiver) == null) return HookRuntime.Decision.PROCEED;
                if ((Boolean) stockAnimationRunning.invoke(taskAnimationManager.get(receiver)))
                    return HookRuntime.Decision.PROCEED;
                long id = target.beginGesture(event.getX(), event.getY(), event.getEventTime(), lifetime);
                if (id == 0) return HookRuntime.Decision.PROCEED;
                consumer = receiver; owner = target; gestureId = id; overviewOwner = null;
                owned = true; captured = aborted = false;
                float height = context.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds().height();
                gesture.begin(event.getX(), event.getY(), event.getEventTime(), height,
                    ViewConfiguration.get(context).getScaledTouchSlop());
                main.postDelayed(timeout, 15000);
                Log.i("IoncherHook", "Quickstep stream admitted by SystemUI");
            } else if (!owned) return HookRuntime.Decision.PROCEED;
            else {
                int action = event.getActionMasked();
                if (event.getPointerCount() != 1) { action = MotionEvent.ACTION_CANCEL; aborted = true; }
                if (!aborted || action == MotionEvent.ACTION_CANCEL) {
                    gesture.move(event.getX(), event.getY(), event.getEventTime());
                    if (!captured && gesture.shouldCapture() && action == MotionEvent.ACTION_MOVE) {
                        // Pilfer through the SAME monitor that delivered this event. No CANCEL race.
                        pilfer.invoke(monitor.get(receiver));
                        captured = true;
                    }
                    owner.updateGesture(gestureId, action, event.getX(), event.getY(), event.getEventTime());
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP ||
                    event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    int destination = gesture.end(event.getX(), event.getY(), event.getEventTime(),
                        aborted || action == MotionEvent.ACTION_CANCEL);
                    if (destination == Protocol.GESTURE_RECENTS) { overviewOwner = owner; overviewId = gestureId; }
                    finishConsumer();
                }
            }
        } catch (ReflectiveOperationException | RemoteException | RuntimeException error) {
            Log.w("IoncherHook", "Quickstep relay failed; cancelling admitted gesture", error);
            if (owned) abandon(true);
        }
        // Never feed half of an admitted gesture to stock. The next DOWN can use stock again.
        return owned ? HookRuntime.Decision.returned(null) : HookRuntime.Decision.PROCEED;
    }

    private void finishConsumer() throws ReflectiveOperationException {
        Object previous = consumer;
        consumer = null; owner = null; gestureId = 0;
        main.removeCallbacks(timeout);
        if (previous != null) complete.invoke(previous);
    }
    private void abandon(boolean resetConsumer) {
        if (consumer == null) return;
        try {
            if (owner != null) owner.updateGesture(gestureId, MotionEvent.ACTION_CANCEL, 0, 0,
                android.os.SystemClock.uptimeMillis());
        } catch (RemoteException | RuntimeException error) {
            // SystemUI's timeout/death recipient also owns recovery.
        }
        if (resetConsumer) {
            try { finishConsumer(); }
            catch (ReflectiveOperationException error) { Log.w("IoncherHook", "Quickstep cleanup failed", error); }
        } else {
            // Stock is about to replace this consumer. Recycle it without resetting the new consumer.
            Object previous = consumer;
            consumer = null; owner = null; gestureId = 0;
            main.removeCallbacks(timeout);
            try {
                cleanup.invoke(previous);
            } catch (ReflectiveOperationException error) { Log.w("IoncherHook", "Old consumer cleanup failed", error); }
        }
    }
    private void bind() {
        try {
            if (bound) return;
            if (context.getPackageManager().checkSignatures("dev.ioncher.hook",
                Protocol.LAUNCHER_PACKAGE) != PackageManager.SIGNATURE_MATCH) {
                main.postDelayed(this::bind, 5000);
                return;
            }
            bound = context.bindService(new Intent().setComponent(new ComponentName(
                Protocol.LAUNCHER_PACKAGE, Protocol.INPUT_SERVICE_CLASS)), this, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException error) { Log.w("IoncherHook", "Input service unavailable", error); }
        if (!bound) main.postDelayed(this::bind, 5000);
    }
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        worker.post(() -> {
            try {
                IQuickstepRelay relay = IQuickstepRelay.Stub.asInterface(binder);
                if (relay.getProtocolVersion() != Protocol.VERSION) return;
                poll(relay);
            } catch (RemoteException | RuntimeException error) {
                input = null;
                Log.w("IoncherHook", "Input relay authentication failed", error);
            }
        });
    }
    private void poll(IQuickstepRelay relay) {
        if (!bound) return;
        try {
            IQuickstepInput next = relay.getInputSession();
            IQuickstepInput old = input;
            if (old == null || next == null || !old.asBinder().equals(next.asBinder())) {
                if (old != null) main.post(() -> abandon(true));
                if (old != null && death != null) old.asBinder().unlinkToDeath(death, 0);
                input = null;
                if (next != null && next.getProtocolVersion() == Protocol.VERSION) {
                    IBinder.DeathRecipient recipient = () -> { input = null; main.post(() -> abandon(true)); };
                    next.asBinder().linkToDeath(recipient, 0);
                    death = recipient;
                    input = next;
                }
            }
            worker.postDelayed(() -> poll(relay), 500);
        } catch (RemoteException | RuntimeException error) { input = null; }
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        input = null; main.post(() -> { overviewOwner = null; abandon(true); });
    }
    @Override public void onBindingDied(ComponentName name) {
        onServiceDisconnected(name);
        if (bound) { context.unbindService(this); bound = false; }
        main.postDelayed(this::bind, 1000);
    }
    @Override public void onNullBinding(ComponentName name) { onBindingDied(name); }
}
