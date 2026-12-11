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
import dev.ioncher.bridge.GestureDirection;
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
    private Field monitor, taskAnimationManager, deferredDown, squaredSlop;
    private Object pendingConsumer;
    private GestureDirection direction;
    private float downX, downY;
    private long downTime;
    private Object consumer;
    private IQuickstepInput owner;
    private final Binder lifetime = new Binder();
    private long gestureId;
    private IQuickstepInput overviewOwner;
    private long overviewId;
    private long returnTapId, returnTapDown, homeTapUntil;
    private IQuickstepInput tapOwner;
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
            deferredDown = other.getDeclaredField("mIsDeferredDownTarget");
            deferredDown.setAccessible(true);
            if (deferredDown.getType() != boolean.class) throw new NoSuchFieldException("Deferred DOWN type");
            squaredSlop = other.getDeclaredField("mSquaredTouchSlop");
            squaredSlop.setAccessible(true);
            if (squaredSlop.getType() != float.class) throw new NoSuchFieldException("Touch slop type");
            stockAnimationRunning = taskAnimationManager.getType().getMethod("isRecentsAnimationRunning");
            monitor = other.getDeclaredField("mInputMonitorCompat");
            monitor.setAccessible(true);
            pilfer = monitor.getType().getMethod("pilferPointers");
            Method switched = other.getDeclaredMethod("onConsumerAboutToBeSwitched");
            Method created = service.getMethod("onCreate"), destroyed = service.getMethod("onDestroy");
            var constructor = other.getDeclaredConstructor(Context.class,
                Class.forName("com.android.quickstep.RecentsAnimationDeviceState", false, loader),
                taskAnimationManager.getType(), Class.forName("com.android.quickstep.GestureState", false, loader),
                boolean.class, java.util.function.Consumer.class, monitor.getType(),
                Class.forName("com.android.systemui.shared.system.InputChannelCompat$InputEventReceiver", false, loader),
                boolean.class, Class.forName("com.android.quickstep.AbsSwipeUpHandler$Factory", false, loader));
            Class<?> recentsReceiver = Class.forName(
                "com.android.systemui.shared.system.InputConsumerController$InputEventReceiver", false, loader);
            Method recentsInput = recentsReceiver.getDeclaredMethod("onInputEvent", android.view.InputEvent.class);
            // Older Quickstep versions expose the single monitor callback. The relay
            // is optional: an unknown monitor leaves the named consumer and stock intact.
            installHomeTaps(service);
            hooks.beforeConstructor(constructor, (receiver, args) -> {
                // Construct the same stock consumer in its supported deferred-start mode.
                // Avoid mutating final fields after construction (ART may fold their reads).
                if (input != null) args[4] = true;
                return HookRuntime.Decision.PROCEED;
            });
            hooks.before(recentsInput, (receiver, args) -> {
                if (overviewOwner != null && args[0] instanceof MotionEvent event && event.getDownTime() != returnTapDown) {
                    try {
                        if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) && (Integer) displayId.invoke(event) == 0)
                            overviewOwner.overviewInput(overviewId,
                                event.getPointerCount() == 1 ? event.getActionMasked() : MotionEvent.ACTION_CANCEL, event.getX(),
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
                if (pendingConsumer == receiver) pendingConsumer = null;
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
                pendingConsumer = null;
                input = null;
                overviewOwner = tapOwner = null;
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

    private void installHomeTaps(Class<?> service) {
        try {
            Field serviceMonitor = service.getDeclaredField("mInputMonitorCompat");
            serviceMonitor.setAccessible(true);
            if (serviceMonitor.getType() != monitor.getType()) return;
            Method event = service.getDeclaredMethod("onInputEvent", android.view.InputEvent.class);
            hooks.before(event, (receiver, args) -> {
                if (!(args[0] instanceof MotionEvent touch) || !touch.isFromSource(InputDevice.SOURCE_TOUCHSCREEN))
                    return HookRuntime.Decision.PROCEED;
                try {
                    if ((Integer) displayId.invoke(touch) != 0) return HookRuntime.Decision.PROCEED;
                    int action = touch.getPointerCount() == 1 ? touch.getActionMasked() : MotionEvent.ACTION_CANCEL;
                    if (action == MotionEvent.ACTION_DOWN) {
                        tapOwner = null;
                        IQuickstepInput target = overviewOwner;
                        if (touch.getDownTime() > homeTapUntil || target == null || input != target) return HookRuntime.Decision.PROCEED;
                        Object channel = serviceMonitor.get(receiver);
                        if (channel == null || !target.beginHomeTap(overviewId, touch.getX(), touch.getY(), touch.getDownTime()))
                            return HookRuntime.Decision.PROCEED;
                        pilfer.invoke(channel);
                        tapOwner = target; returnTapId = overviewId; returnTapDown = touch.getDownTime();
                    } else if (tapOwner != null && action >= MotionEvent.ACTION_UP && action <= MotionEvent.ACTION_CANCEL) {
                        tapOwner.overviewInput(returnTapId, action, touch.getX(), touch.getY(),
                            touch.getDownTime(), touch.getEventTime());
                        if (action != MotionEvent.ACTION_MOVE) tapOwner = null;
                    }
                } catch (ReflectiveOperationException | RemoteException | RuntimeException error) {
                    tapOwner = null;
                    Log.w("IoncherHook", "HOME tap relay unavailable", error);
                }
                // The stock callback and input acknowledgement always run exactly once.
                return HookRuntime.Decision.PROCEED;
            });
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            Log.i("IoncherHook", "HOME tap monitor contract unavailable; named relay retained");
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
                if (!deferredDown.getBoolean(receiver)) return HookRuntime.Decision.PROCEED;
                android.graphics.Rect bounds = context.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds();
                float edge = 28 * context.getResources().getDisplayMetrics().density;
                if (bounds.width() >= bounds.height() || event.getY() < bounds.height() - edge)
                    return HookRuntime.Decision.PROCEED;
                GestureDirection nextDirection = new GestureDirection(event.getX(), event.getY(),
                    squaredSlop.getFloat(receiver));
                // Let stock process DOWN exactly once, but postpone its animation until direction
                // is known. Horizontal gestures subsequently follow stock's own deferred path.
                pendingConsumer = receiver;
                direction = nextDirection;
                downX = event.getX(); downY = event.getY(); downTime = event.getEventTime();
                return HookRuntime.Decision.PROCEED;
            }
            if (!owned && pendingConsumer == receiver) {
                if (event.getActionMasked() != MotionEvent.ACTION_MOVE || event.getPointerCount() != 1) {
                    if (event.getActionMasked() != MotionEvent.ACTION_DOWN) pendingConsumer = null;
                    return HookRuntime.Decision.PROCEED;
                }
                GestureDirection.Owner choice = direction.move(event.getX(), event.getY());
                if (choice == GestureDirection.Owner.PENDING) return HookRuntime.Decision.PROCEED;
                pendingConsumer = null;
                if (choice == GestureDirection.Owner.STOCK) {
                    Log.i("IoncherHook", "Horizontal/diagonal gesture retained by Quickstep");
                    return HookRuntime.Decision.PROCEED;
                }
                IQuickstepInput target = input;
                if (target == null) return HookRuntime.Decision.PROCEED;
                long id = target.beginGesture(downX, downY, downTime, lifetime);
                if (id == 0) return HookRuntime.Decision.PROCEED;
                consumer = receiver; owner = target; gestureId = id; overviewOwner = null;
                owned = true; captured = aborted = false;
                float height = context.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds().height();
                gesture.begin(downX, downY, downTime, height,
                    ViewConfiguration.get(context).getScaledTouchSlop());
                main.postDelayed(timeout, 15000);
                Log.i("IoncherHook", "Vertical Quickstep stream admitted after direction lock");
            }
            if (!owned) return HookRuntime.Decision.PROCEED;
            {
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
                    if (destination == Protocol.GESTURE_RECENTS || destination == Protocol.GESTURE_HOME) {
                        overviewOwner = owner; overviewId = gestureId;
                        homeTapUntil = destination == Protocol.GESTURE_HOME ? event.getEventTime() + 1500 : 0;
                    }
                    finishConsumer();
                }
            }
        } catch (ReflectiveOperationException | RemoteException | RuntimeException error) {
            if (pendingConsumer == receiver) pendingConsumer = null;
            Log.w("IoncherHook", "Quickstep relay failed; cancelling admitted gesture", error);
            if (owned) abandon(true);
        }
        // Stock saw DOWN; after admission its unused consumer is cleaned without running MOVE/UP.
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
        input = null; main.post(() -> { overviewOwner = tapOwner = null; abandon(true); });
    }
    @Override public void onBindingDied(ComponentName name) {
        onServiceDisconnected(name);
        if (bound) { context.unbindService(this); bound = false; }
        main.postDelayed(this::bind, 1000);
    }
    @Override public void onNullBinding(ComponentName name) { onBindingDied(name); }
}
