package dev.ioncher.hook;

import android.content.Context;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Looper;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.Constructor;
import dev.ioncher.bridge.NavigationGesture;
import dev.ioncher.bridge.RecentsGesture;
import dev.ioncher.bridge.Protocol;

/** SystemUI-owned channels, created only after explicit stock disposal acknowledgement. */
final class ProviderInput {
    private final Context context;
    private final InteractiveRecents recents;
    private final Runnable failure;
    private final Class<?> channelType, listenerType;
    private final Method monitorDispose, pilfer, monitorCreate, monitorChannel, createConsumer, destroyConsumer;
    private final Object inputManager, windowManager;
    private final Constructor<?> receiverConstructor;
    private final Method receiverDispose;
    private Object monitor, receiver, overviewReceiver, overviewChannel;
    private boolean consumerCreated;
    private final Binder consumerToken = new Binder();
    private long gesture;
    private long homeGesture;
    private long returnTap, returnTapDown;
    private boolean horizontal;
    private final NavigationGesture navigation = new NavigationGesture();
    private final RecentsGesture homeMotion = new RecentsGesture();
    private float x, y;
    private long down;
    private boolean pending;
    private boolean accepting;
    private final Binder lifetime = new Binder();
    ProviderInput(Context context, ClassLoader loader, InteractiveRecents recents, Runnable failure)
            throws ReflectiveOperationException {
        this.context = context; this.recents = recents; this.failure = failure;
        Class<?> managerType = Class.forName("android.hardware.input.InputManagerGlobal", false, loader);
        inputManager = managerType.getMethod("getInstance").invoke(null);
        monitorCreate = managerType.getMethod("monitorGestureInput", String.class, int.class);
        Class<?> monitorType = Class.forName("android.view.InputMonitor", false, loader);
        monitorChannel = monitorType.getMethod("getInputChannel");
        listenerType = Class.forName("com.android.systemui.shared.system.InputChannelCompat$InputEventListener", false, loader);
        channelType = Class.forName("android.view.InputChannel", false, loader);
        Class<?> receiverType = Class.forName("com.android.systemui.shared.system.InputChannelCompat$InputEventReceiver", false, loader);
        receiverConstructor = receiverType.getConstructor(channelType, Looper.class, Choreographer.class, listenerType);
        monitorDispose = monitorType.getMethod("dispose");
        pilfer = monitorType.getMethod("pilferPointers");
        Method disposable;
        try { disposable = receiverType.getMethod("dispose"); }
        catch (NoSuchMethodException optimized) {
            disposable = Class.forName("android.view.InputEventReceiver", false, loader).getMethod("dispose");
        }
        receiverDispose = disposable;
        windowManager = Class.forName("android.view.WindowManagerGlobal", false, loader)
            .getMethod("getWindowManagerService").invoke(null);
        Class<?> wmType = Class.forName("android.view.IWindowManager", false, loader);
        createConsumer = wmType.getMethod("createInputConsumer", android.os.IBinder.class, String.class, int.class, channelType);
        destroyConsumer = wmType.getMethod("destroyInputConsumer", String.class, int.class);
    }
    void start() throws ReflectiveOperationException {
        monitor = monitorCreate.invoke(inputManager, "Ioncher Quickstep", 0);
        Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[]{listenerType},
            (object, method, args) -> {
                if (method.getName().equals("onInputEvent")) receive((InputEvent) args[0], false);
                return objectMethod(object, method, args, null);
            });
        receiver = receiverConstructor.newInstance(monitorChannel.invoke(monitor),
            Looper.getMainLooper(), Choreographer.getInstance(), listener);
        Object overview = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[]{listenerType},
            (object, method, args) -> {
                if (method.getName().equals("onInputEvent")) receive((InputEvent) args[0], true);
                return objectMethod(object, method, args, null);
            });
        overviewChannel = channelType.getConstructor().newInstance();
        // Unlike InputConsumerController, never destroy an existing named channel to make room.
        // The stock disposal ack is a prerequisite, and create failure cannot steal other input.
        createConsumer.invoke(windowManager, consumerToken, "recents_animation_input_consumer", 0, overviewChannel);
        consumerCreated = true;
        overviewReceiver = receiverConstructor.newInstance(overviewChannel,
            Looper.getMainLooper(), Choreographer.getInstance(), overview);
        accepting = true;
    }
    private void receive(InputEvent event, boolean overview) {
        // InputChannelCompat A14 does not protect finishInputEvent with finally. Never throw
        // out of its listener: failure schedules drain/disposal on the main queue instead.
        try {
            if (!accepting) return;
            if (!(event instanceof MotionEvent motion) || !motion.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return;
            if (overview) {
                long id = recents.overviewInputSession();
                if (id != 0 && gesture == 0 && motion.getDownTime() != returnTapDown)
                    recents.overviewLocal(id, motion.getPointerCount() == 1 ? motion.getActionMasked() : MotionEvent.ACTION_CANCEL,
                        motion.getX(), motion.getY(),
                        motion.getDownTime(), motion.getEventTime());
                return;
            }
            int action = motion.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (gesture != 0 || homeGesture != 0)
                    recents.abandonProviderDrag(gesture, homeGesture, down, lifetime);
                gesture = homeGesture = returnTap = 0;
                pending = horizontal = false;
            }
            if (returnTap != 0) {
                int routedAction = motion.getPointerCount() == 1 ? action : MotionEvent.ACTION_CANCEL;
                recents.overviewLocal(returnTap, routedAction, motion.getX(), motion.getY(),
                    motion.getDownTime(), motion.getEventTime());
                if (routedAction == MotionEvent.ACTION_UP || routedAction == MotionEvent.ACTION_CANCEL) returnTap = 0;
                return;
            }
            if (gesture == 0 && homeGesture == 0 && action == MotionEvent.ACTION_DOWN && motion.getPointerCount() == 1) {
                long id = recents.homeTapSession();
                if (id != 0 && recents.beginHomeTapLocal(id, motion.getX(), motion.getY(), motion.getDownTime())) {
                    // Early taps may never reach the named consumer. Reuse this monitor only.
                    pilfer.invoke(monitor);
                    returnTap = id; returnTapDown = motion.getDownTime();
                    pending = horizontal = false;
                    return;
                }
            }
            if (motion.getPointerCount() != 1) {
                if (gesture != 0) recents.updateLocal(gesture, MotionEvent.ACTION_CANCEL,
                    motion.getX(), motion.getY(), motion.getEventTime());
                if (homeGesture != 0) recents.homeProgress(homeGesture, homeMotion.progress(), Protocol.GESTURE_CANCEL);
                gesture = homeGesture = 0; pending = horizontal = false; return;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                x = motion.getX(); y = motion.getY(); down = motion.getEventTime();
                pending = gesture == 0 && bounds.width() < bounds.height() &&
                    x >= 0 && x <= bounds.width() && y <= bounds.height() &&
                    y >= bounds.height() - 28 * context.getResources().getDisplayMetrics().density;
                if (pending) navigation.begin(x, y, down, bounds.width(), ViewConfiguration.get(context).getScaledTouchSlop());
            }
            if (pending && action == MotionEvent.ACTION_MOVE) {
                int direction = navigation.move(motion.getX(), motion.getY(), motion.getEventTime());
                if (direction == NavigationGesture.PENDING) return;
                pending = false;
                // A finger resting on the navigation edge is not an adapter failure. The
                // cross-process input contract deliberately rejects stale initial samples.
                if (motion.getEventTime() - down > 1000) return;
                if (direction == NavigationGesture.VERTICAL) {
                    if (recents.historyActive() || recents.overviewSession() != 0) {
                        pilfer.invoke(monitor);
                        recents.hideOverview(true);
                        return;
                    }
                    InteractiveRecents.GestureStart start =
                        recents.beginProviderGesture(x, y, down, lifetime);
                    homeGesture = start.home();
                    gesture = start.app();
                    if (homeGesture != 0) {
                        homeMotion.begin(x, y, down, context.getSystemService(WindowManager.class)
                            .getMaximumWindowMetrics().getBounds().height(), ViewConfiguration.get(context).getScaledTouchSlop());
                    }
                    if (gesture != 0 || homeGesture != 0) pilfer.invoke(monitor);
                } else if (direction == NavigationGesture.HORIZONTAL && recents.canQuickSwitch()) {
                    horizontal = true;
                    pilfer.invoke(monitor);
                }
            }
            if (horizontal && action == MotionEvent.ACTION_MOVE)
                navigation.move(motion.getX(), motion.getY(), motion.getEventTime());
            if (homeGesture != 0) {
                homeMotion.move(motion.getX(), motion.getY(), motion.getEventTime());
                int destination = Protocol.GESTURE_DRAG;
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    int release = homeMotion.end(motion.getX(), motion.getY(), motion.getEventTime(), action == MotionEvent.ACTION_CANCEL);
                    destination = release == Protocol.GESTURE_CANCEL ? Protocol.GESTURE_CANCEL : Protocol.GESTURE_RECENTS;
                }
                recents.homeProgress(homeGesture, homeMotion.progress(), destination);
            }
            if (gesture != 0 && action != MotionEvent.ACTION_DOWN)
                recents.updateLocal(gesture, action, motion.getX(), motion.getY(), motion.getEventTime());
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (horizontal) {
                    int direction = navigation.end(motion.getX(), motion.getY(), motion.getEventTime(), action == MotionEvent.ACTION_CANCEL);
                    if (direction != 0) recents.quickSwitch(direction);
                }
                pending = horizontal = false; gesture = homeGesture = 0;
            }
        } catch (ReflectiveOperationException | RuntimeException error) { pause(); failure.run(); }
    }
    void pause() { accepting = false; pending = false; }
    void dispose() throws ReflectiveOperationException {
        pause();
        // Keep each reference until its disposal succeeds. Never acknowledge partial teardown.
        if (consumerCreated) { destroyConsumer.invoke(windowManager, "recents_animation_input_consumer", 0); consumerCreated = false; }
        if (overviewReceiver != null) { disposeReceiver(overviewReceiver); overviewReceiver = null; overviewChannel = null; }
        if (overviewChannel != null) { channelType.getMethod("dispose").invoke(overviewChannel); overviewChannel = null; }
        if (receiver != null) { disposeReceiver(receiver); receiver = null; }
        if (monitor != null) { monitorDispose.invoke(monitor); monitor = null; }
        gesture = homeGesture = returnTap = returnTapDown = 0; pending = horizontal = false;
    }
    private void disposeReceiver(Object wrapper) throws ReflectiveOperationException {
        Object disposable = receiverDispose.getDeclaringClass().isInstance(wrapper)
            ? wrapper : PrivateAccess.get(wrapper, "mReceiver");
        receiverDispose.invoke(disposable);
    }
    private static Object objectMethod(Object object, Method method, Object[] args, Object fallback) {
        return switch (method.getName()) {
            case "toString" -> "IoncherInputListener";
            case "hashCode" -> System.identityHashCode(object);
            case "equals" -> object == args[0];
            default -> fallback;
        };
    }
}
