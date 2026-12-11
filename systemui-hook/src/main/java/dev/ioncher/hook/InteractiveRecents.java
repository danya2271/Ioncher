package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.ViewConfiguration;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.RecentsGesture;
import dev.ioncher.bridge.GestureInput;
import dev.ioncher.bridge.IQuickstepInput;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Primary-display fullscreen gesture adapter; admission requires a compatible enabled client. */
final class InteractiveRecents {
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final RecentsAccess access;
    private final java.util.function.Supplier<ActivityManager.RunningTaskInfo> foregroundTask;
    private final java.util.function.ToLongFunction<ActivityManager.RunningTaskInfo> homeGestureStarter;
    private final AtomicLong ids = new AtomicLong();
    private volatile Session active;
    private final List<Runnable> drainListeners = new ArrayList<>();
    private HistoryOverview history;
    private volatile int quickstepUid = -1;
    private final String descriptor = "android.view.IRecentsAnimationRunner";

    InteractiveRecents(Context context, Handler main, BridgeClient client, RecentsAccess access) {
        this(context, main, client, access, () -> ForegroundTasks.current(context));
    }
    InteractiveRecents(Context context, Handler main, BridgeClient client, RecentsAccess access,
                       java.util.function.Supplier<ActivityManager.RunningTaskInfo> foregroundTask) {
        this(context, main, client, access, foregroundTask, null);
    }
    InteractiveRecents(Context context, Handler main, BridgeClient client, RecentsAccess access,
                       java.util.function.Supplier<ActivityManager.RunningTaskInfo> foregroundTask,
                       java.util.function.ToLongFunction<ActivityManager.RunningTaskInfo> homeGestureStarter) {
        this.context = context; this.main = main; this.client = client; this.access = access;
        this.foregroundTask = foregroundTask;
        this.homeGestureStarter = homeGestureStarter;
        // The stock Quickstep relay can enter from an app too. Only the provider
        // enables gestures that start in HOME; settled app overview works in both.
        history = new HistoryOverview(context, main, client, () -> false);
    }
    void prepareQuickstepAuthentication() throws android.content.pm.PackageManager.NameNotFoundException {
        try { quickstepUid = QuickstepCaller.resolveUid(context); }
        catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException error) {
            // A failed refresh must not leave a previously authorized UID.
            quickstepUid = -1;
            throw error;
        }
    }
    final IQuickstepInput input = new IQuickstepInput.Stub() {
        @Override public int getProtocolVersion() { authenticateQuickstepAdmission(); return Protocol.VERSION; }
        @Override public long beginGesture(float x, float y, long time, IBinder lifetime) {
            authenticateQuickstepAdmission(); return beginLocal(x, y, time, lifetime);
        }
        @Override public void updateGesture(long id, int action, float x, float y, long time) {
            authenticateQuickstep(); updateLocal(id, action, x, y, time);
        }
        @Override public boolean beginHomeTap(long id, float x, float y, long down) {
            authenticateQuickstep(); return beginHomeTapLocal(id, x, y, down);
        }
        @Override public void overviewInput(long id, int action, float x, float y, long down, long time) {
            authenticateQuickstep(); overviewLocal(id, action, x, y, down, time);
        }
    };
    long beginLocal(float x, float y, long time, IBinder lifetime) {
        return beginLocal(x, y, time, lifetime, null, false);
    }
    record GestureStart(long app, long home) {}
    GestureStart beginProviderGesture(float x, float y, long time, IBinder lifetime) {
        GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
        if (lifetime == null) return new GestureStart(0, 0);
        // Re-catch uses the owned session's pose, not another foreground query.
        if (active != null) return new GestureStart(beginLocal(x, y, time, lifetime), 0);
        ActivityManager.RunningTaskInfo foreground = foregroundTask.get();
        if (foreground == null || ForegroundTasks.isHome(foreground)) {
            var opening = client.openingTask();
            if (opening != null) foreground = opening;
        }
        if (ForegroundTasks.isHome(foreground)) return new GestureStart(0,
            homeGestureStarter == null ? beginHomeGesture(foreground) : homeGestureStarter.applyAsLong(foreground));
        return new GestureStart(beginLocal(x, y, time, lifetime, foreground, true), 0);
    }
    private long beginLocal(float x, float y, long time, IBinder lifetime,
                            ActivityManager.RunningTaskInfo foreground, boolean supplied) {
        GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
        synchronized (InteractiveRecents.this) {
            if (lifetime == null) return 0;
            Session current = active;
            boolean catching = current != null && current.shellOwnsMotion && !current.done.get() &&
                current.localMotion != null && (current.destination == Protocol.GESTURE_HOME ||
                    current.localMotion.reopening() || current.localMotion.openingTask()) &&
                current.localMotion.canCatch() && current.lifetime == lifetime;
            if ((current != null && !catching) || !eligible(false)) return 0;
            Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
            float density = context.getResources().getDisplayMetrics().density;
            if (bounds.width() >= bounds.height() || x < 0 || x > bounds.width() ||
                y < bounds.height() - 28 * density || y > bounds.height()) return 0;
            if (catching) {
                ShellRecentsMotion caughtMotion = current.localMotion;
                if (!caughtMotion.requestCatch()) return 0;
                synchronized (current) {
                    // A deliberate new finger gesture supersedes the resumed icon launch.
                    current.resumeClaim = null;
                    current.gestureDownAt = time;
                    current.homeRequestedAt = 0;
                    current.inputOrder = new GestureInput(time);
                    current.gesture.begin(x, y, time, bounds.height(), ViewConfiguration.get(context).getScaledTouchSlop());
                    current.destination = Protocol.GESTURE_DRAG;
                    current.pendingProgress = current.pendingVelocity = current.pendingHorizontal = 0;
                    current.inputQueued = false;
                    access.executor.execute(() -> { if (!current.done.get()) caughtMotion.catchGesture(); });
                }
                return current.id;
            }
            Session session = new Session(ids.incrementAndGet());
            try {
                if (!supplied) {
                    foreground = foregroundTask.get();
                    if (foreground == null || ForegroundTasks.isHome(foreground)) {
                        var opening = client.openingTask();
                        if (opening != null) foreground = opening;
                    }
                }
                if (!isFullscreenApp(foreground)) return 0;
                session.gestureDownAt = time;
                session.configureGesture(foreground);
                // Validate all private contracts and arm recovery before direction-locked admission.
                session.prepareRunner();
                session.inputOrder = new GestureInput(time);
                session.lifetime = lifetime;
                session.inputDeath = () -> main.post(() -> session.finish(false));
                lifetime.linkToDeath(session.inputDeath, 0);
                if (!main.postDelayed(session.timeout, session.platformGesture ? 15000 : 1500)) {
                    lifetime.unlinkToDeath(session.inputDeath, 0);
                    return 0;
                }
                session.gesture.begin(x, y, time, bounds.height(),
                    ViewConfiguration.get(context).getScaledTouchSlop());
                active = session;
                session.start();
                Log.i("IoncherHook", "Quickstep gesture admitted; recovery armed, downToAdmissionMs=" +
                    (SystemClock.uptimeMillis() - time));
                return session.id;
            } catch (ReflectiveOperationException | android.os.RemoteException | RuntimeException error) {
                main.removeCallbacks(session.timeout);
                if (session.inputDeath != null && lifetime.isBinderAlive())
                    lifetime.unlinkToDeath(session.inputDeath, 0);
                if (active == session) active = null;
                Log.w("IoncherHook", "Gesture admission rejected; stock retained", error);
                return 0;
            }
        }
    }
    record PendingGesture(int taskId, java.util.function.Predicate<GestureHandoff> install) {}
    PendingGesture pendingGesture(IBinder token) {
        Session session = active;
        if (session == null || session.done.get() || token == null || token != session.parallelToken) return null;
        return new PendingGesture(session.platformOrigin, session::installHandoff);
    }
    void updateLocal(long id, int action, float x, float y, long time) {
        GestureInput.validate(x, y, time, SystemClock.uptimeMillis());
        Session session = active;
        if (session == null || session.id != id) return;
        synchronized (session) {
            if (session.done.get() || active != session) return;
            if (!session.inputOrder.accept(action, time)) return;
            // Policy sees every ordered sample. Coalesce rendering only: dropping motion
            // before velocity/pause detection changes the release decision under load.
            session.gesture.move(x, y, time);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                session.destination = session.gesture.end(x, y, time, action == MotionEvent.ACTION_CANCEL);
                session.endReason = action == MotionEvent.ACTION_CANCEL ? "input-cancel" : "finger-up";
                session.homeRequestedAt = session.destination == Protocol.GESTURE_HOME ? time : 0;
                Log.i("IoncherHook", "Quickstep release; destination=" + session.destination +
                    ", dispatchDelayMs=" + (SystemClock.uptimeMillis() - time));
            }
            session.pendingProgress = session.gesture.progress();
            session.pendingVelocity = session.gesture.velocity();
            session.pendingHorizontal = session.gesture.horizontal();
            if (!session.inputQueued) {
                session.inputQueued = true;
                session.inputQueuedAt = SystemClock.uptimeMillis();
                access.execute(session::drainInput);
            }
        }
    }
    private boolean returningHome(Session session) {
        return session != null && session.published && !session.done.get() && session.shellOwnsMotion &&
            session.destination == Protocol.GESTURE_HOME && session.localMotion != null && client.canRecents();
    }
    long homeTapSession() {
        Session session = active;
        return returningHome(session) ? session.id : 0;
    }
    boolean beginHomeTapLocal(long id, float x, float y, long down) {
        long now = SystemClock.uptimeMillis();
        GestureInput.validate(x, y, down, now);
        Session session = active;
        if (!returningHome(session) || session.id != id || now - down > 120) return false;
        ShellRecentsMotion motion = session.localMotion;
        Rect viewport = session.display;
        if (motion == null || viewport == null || x < viewport.left || x >= viewport.right || y < viewport.top ||
            y >= viewport.bottom - 28 * context.getResources().getDisplayMetrics().density) return false;
        // Undo compositor retreat and the launcher workspace scale. Tile geometry is
        // published at rest; the Shell and launcher apply these about the viewport centre.
        float scale = (1f - .12f * motion.homeDepth()) * (1f - .12f * session.touchDepth);
        float homeX = viewport.exactCenterX() + (x - viewport.exactCenterX()) / scale;
        float homeY = viewport.exactCenterY() + (y - viewport.exactCenterY()) / scale;
        String tile = client.homeTileAt(homeX, homeY);
        if (tile == null) return false;
        var keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked()) return false;
        synchronized (session.homeTouch) {
            // The monitor and the named consumer may see the same finger.
            if (session.homeTouch.down == down) return session.homeTouch.component != null;
            if (down < session.homeTouch.down) return false;
            if (!returningHome(session) || active != session || !motion.homeTap(MotionEvent.ACTION_DOWN, now))
                return false;
            session.homeTouch.begin(tile, x, y, homeX, homeY, down);
            return true;
        }
    }
    void overviewLocal(long id, int action, float x, float y, long down, long time) {
        long now = SystemClock.uptimeMillis();
        GestureInput.validate(x, y, time, now);
        if (down < 1 || down > time || time - down > 15000 || action < 0 || action > 3)
            throw new IllegalArgumentException("Invalid overview input");
        Session session = active;
        if (session == null || session.id != id || !session.published || session.done.get()) return;
        HomeTouch touch = session.homeTouch;
        ShellRecentsMotion motion = session.localMotion;
        if (action == MotionEvent.ACTION_DOWN && beginHomeTapLocal(id, x, y, down)) return;
        synchronized (touch) {
            if (touch.down == down) {
                if (touch.component == null || time < touch.time) return;
                touch.time = time;
                float dx = x - touch.x, dy = y - touch.y;
                boolean moved = dx * dx + dy * dy > touch.slop * touch.slop;
                if (moved || action == MotionEvent.ACTION_CANCEL || time - down > 250 || !returningHome(session)) {
                    touch.component = null;
                    if (motion != null) motion.homeTap(MotionEvent.ACTION_CANCEL, now);
                } else if (action == MotionEvent.ACTION_UP) {
                    String component = touch.component; touch.component = null;
                    if (motion != null && motion.homeTap(action, now))
                        client.homeTap(id, component, touch.homeX, touch.homeY, time);
                }
                return;
            }
        }
        main.post(() -> {
            if (active == session && !session.done.get() &&
                (session.destination == Protocol.GESTURE_RECENTS || (session.destination == Protocol.GESTURE_HOME
                    ? !session.shellOwnsMotion : session.joinedLaunch)))
                client.overviewInput(id, action, x, y, down, time);
        });
    }
    private static final class HomeTouch {
        final int slop;
        long down, time;
        String component;
        float x, y, homeX, homeY;
        HomeTouch(int slop) { this.slop = slop; }
        void begin(String component, float x, float y, float homeX, float homeY, long down) {
            this.component = component; this.x = x; this.y = y;
            this.homeX = homeX; this.homeY = homeY; this.down = time = down;
        }
    }
    private void authenticateQuickstep() {
        QuickstepCaller.authenticate(quickstepUid, Binder.getCallingUid());
    }
    private void authenticateQuickstepAdmission() {
        int caller = Binder.getCallingUid();
        try { prepareQuickstepAuthentication(); }
        catch (android.content.pm.PackageManager.NameNotFoundException error) {
            throw new SecurityException("Quickstep missing", error);
        }
        QuickstepCaller.authenticate(quickstepUid, caller);
    }
    boolean available() { return access.ready(); }
    void history(HistoryOverview value) { history = value; }
    void checkOverviewForeground() { if (history != null) history.checkForeground(); }
    long beginHomeGesture(ActivityManager.RunningTaskInfo foreground) {
        return active == null && history != null && !client.windowAnimating() ? history.begin(foreground) : 0;
    }
    void homeProgress(long id, float progress, int destination) {
        if (history != null) history.progress(id, progress, destination);
    }
    boolean canQuickSwitch() { return active == null && history != null && !history.active() && history.allowed(); }
    boolean historyActive() { return history != null && history.active(); }
    void quickSwitch(int direction) { if (canQuickSwitch()) history.quickSwitch(direction); }
    long overviewSession() {
        Session session = active;
        return session != null && !session.done.get() && session.destination == Protocol.GESTURE_RECENTS
            ? session.id : 0;
    }
    long overviewInputSession() {
        Session session = active;
        return session != null && !session.done.get() && session.published &&
            (session.destination == Protocol.GESTURE_RECENTS || session.destination == Protocol.GESTURE_HOME ||
                session.joinedLaunch)
            ? session.id : 0;
    }
    void showOverview(boolean toggle) {
        if (history != null && (history.active() || active == null) && history.show(toggle)) return;
        Session session = active;
        if (session != null) {
            if (toggle) session.finish(false);
            else { session.destination = Protocol.GESTURE_RECENTS; access.executor.execute(session::drainInput); }
            return;
        }
        Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        long now = SystemClock.uptimeMillis();
        long id = beginLocal(bounds.width() / 2f, bounds.height() - 1f, now, new Binder());
        session = active;
        if (id != 0 && session != null && session.id == id) {
            session.destination = Protocol.GESTURE_RECENTS;
            session.pendingProgress = 1f;
            access.executor.execute(session::drainInput);
        }
    }
    void hideOverview(boolean home) {
        if (history != null) { if (home) history.goHome(); else history.close(); }
        Session session = active;
        if (session != null) {
            if (home && session.published && session.destination == Protocol.GESTURE_RECENTS) {
                if (session.pipTask) { session.platformHome(); return; }
                session.destination = Protocol.GESTURE_HOME;
                session.inputQueuedAt = SystemClock.uptimeMillis();
                access.execute(session::drainInput);
            } else session.finish(home);
        }
    }
    // A new HOME icon launch must not race a still-running recents controller. Its finish
    // callback and input restoration stay on Shell's queue; only the Binder worker waits.
    boolean finishForLaunch() {
        Session current = active;
        if (current == null) return true;
        java.util.concurrent.CountDownLatch drained = new java.util.concurrent.CountDownLatch(1);
        main.post(() -> {
            synchronized (InteractiveRecents.this) {
                if (active != current) { drained.countDown(); return; }
                drainListeners.add(drained::countDown);
                current.finish(true);
            }
        });
        try { return drained.await(90, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return false; }
    }
    boolean prepareLaunch(ComponentName name, Rect icon, long uptime) {
        Session session = active;
        if (session == null) return true;
        if (session.published && session.shellOwnsMotion && !session.done.get() && eligible(false) &&
            (session.destination == Protocol.GESTURE_HOME || session.joinedLaunch)) {
            ShellRecentsMotion motion = session.localMotion;
            if (motion != null) synchronized (motion) {
                long now = SystemClock.uptimeMillis();
                session.launchJoins.entrySet().removeIf(entry -> now - entry.getKey() > 1000);
                if (active == session && !session.done.get() && session.launchJoins.size() < 8 && motion.awaitLaunch(now)) {
                    session.launchJoins.put(uptime, new LaunchJoin(name, new Rect(icon), uptime));
                    return true;
                }
            }
        }
        return finishForLaunch();
    }
    void cancelLaunch(long uptime) {
        Session session = active;
        if (session == null) return;
        ShellRecentsMotion motion = session.localMotion;
        if (motion != null) synchronized (motion) {
            if (session.launchJoins.remove(uptime) != null) motion.cancelLaunch();
        }
    }
    private record LaunchJoin(ComponentName component, Rect icon, long uptime) {
        boolean matches(ActivityManager.RunningTaskInfo task, long now) {
            return now - uptime >= 0 && now - uptime <= 1000 && LaunchIdentity.matchesTask(component, task);
        }
    }
    boolean resumeReturningApp(ComponentName component, long uptime, dev.ioncher.bridge.ILaunchClaim claim) {
        if (!eligible(false)) return false;
        final String targetActivity;
        try {
            android.content.pm.ActivityInfo info = context.getPackageManager().getActivityInfo(component, 0);
            targetActivity = info.targetActivity;
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return false;
        }
        Session session;
        ShellRecentsMotion motion;
        synchronized (InteractiveRecents.this) {
            session = active;
            if (session == null || session.done.get() || !session.published || !session.shellOwnsMotion ||
                (session.taskIds.size() != 1 && !session.joinedLaunch) || session.destination != Protocol.GESTURE_HOME ||
                !LaunchIdentity.matches(component.flattenToString(), targetActivity,
                    session.taskComponents.stream().map(ComponentName::flattenToString).toList())) return false;
            motion = session.localMotion;
            if (motion == null || !motion.requestReopen()) return false;
        }
        // The launch deadline and this synchronous claim compete on the launcher's atomic
        // gate. Never call foreign Binder while holding the session/admission monitor.
        try {
            if (!claim.claim(uptime)) {
                access.executor.execute(motion::cancelReopenRequest); return false;
            }
        } catch (android.os.RemoteException | RuntimeException error) {
            access.executor.execute(motion::cancelReopenRequest); return false;
        }
        synchronized (session) { session.resumeClaim = claim; session.resumeUptime = uptime; }
        try {
            access.executor.execute(() -> {
                if (session.done.get() || !motion.reopen()) { session.resolveResume(false); return; }
                session.destination = Protocol.GESTURE_CANCEL;
                session.focusRequested = false;
            });
            Log.i("IoncherHook", "Returning live task resumed without a second launch");
            return true;
        } catch (RuntimeException unavailable) {
            session.resolveResume(false); session.finish(false); return true;
        }
    }
    private void abortLaunch(dev.ioncher.bridge.ILaunchClaim claim, long uptime) {
        client.motion(() -> {
            try { claim.aborted(uptime); }
            catch (android.os.RemoteException | RuntimeException error) { /* Launcher/ordinary HOME owns recovery. */ }
        });
    }
    void stopAndDrain(Runnable completed) {
        main.post(() -> {
            if (history != null) history.close();
            synchronized (InteractiveRecents.this) {
                if (active == null) { completed.run(); return; }
                drainListeners.add(completed);
                active.finish(false);
            }
        });
    }
    private boolean eligible() { return eligible(true); }
    private boolean eligible(boolean checkForeground) {
        if (!available() || !client.canRecents()) {
            Log.i("IoncherHook", "Gesture retained by stock: adapter/client not ready");
            return false;
        }
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked()) {
            Log.i("IoncherHook", "Gesture retained by stock: keyguard locked");
            return false;
        }
        // The prototype only supports the default display and gesture navigation.
        int id = context.getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
        if (id == 0 || context.getResources().getInteger(id) != 2) {
            Log.i("IoncherHook", "Gesture retained by stock: gesture navigation inactive"); return false;
        }
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        var resolved = context.getPackageManager().resolveActivity(home, 0);
        if (resolved == null || !Protocol.LAUNCHER_PACKAGE.equals(resolved.activityInfo.packageName)) {
            Log.i("IoncherHook", "Gesture retained by stock: Ioncher is not resolved HOME"); return false;
        }
        if (!checkForeground) return true;
        return isFullscreenApp(ForegroundTasks.current(context));
    }
    private boolean isFullscreenApp(ActivityManager.RunningTaskInfo foreground) {
        if (foreground == null) return false;
        try {
            Object config = field(foreground, "configuration");
            Object window = field(config, "windowConfiguration");
            if ((Integer) window.getClass().getMethod("getWindowingMode").invoke(window) != 1 ||
                (Integer) window.getClass().getMethod("getActivityType").invoke(window) != 1) {
                Log.i("IoncherHook", "Gesture retained by stock: foreground not a fullscreen app"); return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            Log.w("IoncherHook", "Gesture task contract unavailable", unknown); return false;
        }
    }
    void clientDied() { main.post(() -> {
        if (history != null) history.close();
        if (active != null) active.finish(false);
    }); }
    private void launchPlatformHome(int expectedTask) {
        client.worker(() -> {
            if (!eligible(false)) return;
            var foreground = ForegroundTasks.current(context);
            if (foreground == null || foreground.taskId != expectedTask) return;
            try {
                context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setComponent(new ComponentName(Protocol.LAUNCHER_PACKAGE, "dev.ioncher.launcher.HomeActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), android.app.ActivityOptions.makeBasic().toBundle());
                client.wallpaperInset(0f);
            } catch (RuntimeException error) { Log.w("IoncherHook", "Platform PiP HOME unavailable", error); }
        });
    }
    private final class Session {
        final long id;
        final AnimationSettings settings = client.animationSettings();
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicBoolean shellCancelled = new AtomicBoolean();
        final AtomicBoolean cancelCleanupQueued = new AtomicBoolean();
        final AtomicBoolean controllerFinished = new AtomicBoolean();
        final AtomicBoolean cleaned = new AtomicBoolean();
        final RecentsGesture gesture = new RecentsGesture();
        volatile boolean platformGesture;
        boolean pipTask;
        int platformOrigin = -1;
        void configureGesture(ActivityManager.RunningTaskInfo foreground) {
            pipTask = PipTaskPolicy.platformHome(context, foreground);
            platformGesture = pipTask;
            platformOrigin = foreground == null ? -1 : foreground.taskId;
        }
        void platformHome() {
            endReason = "platform-pip-home";
            finish(false, () -> launchPlatformHome(platformOrigin));
        }
        dev.ioncher.bridge.ILaunchClaim resumeClaim;
        long resumeUptime;
        void resolveResume(boolean success) {
            dev.ioncher.bridge.ILaunchClaim claim;
            long uptime;
            synchronized (this) { claim = resumeClaim; uptime = resumeUptime; resumeClaim = null; }
            if (!success && claim != null) abortLaunch(claim, uptime);
        }
        GestureHandoff handoff = new GestureHandoff();
        private IBinder parallelToken; // Shell-executor confined.
        volatile boolean wallpaperAdopted;
        volatile ShellRecentsMotion localMotion;
        final java.util.concurrent.ConcurrentHashMap<Long, LaunchJoin> launchJoins = new java.util.concurrent.ConcurrentHashMap<>();
        volatile boolean joinedLaunch;
        int foregroundTask = -1;
        volatile boolean shellOwnsMotion;
        Method corners;
        Rect display;
        IBinder lifetime;
        IBinder.DeathRecipient inputDeath;
        volatile long gestureDownAt, homeRequestedAt;
        GestureInput inputOrder;
        final HomeTouch homeTouch = new HomeTouch(ViewConfiguration.get(context).getScaledTouchSlop());
        volatile float touchDepth;
        float pendingProgress, pendingVelocity, pendingHorizontal;
        boolean inputQueued;
        final long admittedAt = SystemClock.uptimeMillis();
        boolean firstSurface;
        volatile long inputQueuedAt;
        long targetsReadyAt;
        final GestureBackdrop gestureBackdrop = new GestureBackdrop();
        final Map<Integer, Rect> iconBounds = new java.util.HashMap<>();
        private float lastDepth = Float.NaN;
        private long depthSentAt;
        private record Owned(SurfaceControl app, SurfaceControl parent, SurfaceControl wrapper) {}
        private record Backdrop(Owned surface, float centerX, float centerY) {}
        final List<Owned> surfaces = new ArrayList<>();
        final List<Rect> taskBounds = new ArrayList<>();
        final List<Backdrop> wallpapers = new ArrayList<>();
        WallpaperMirror.Lease wallpaperMirror;
        Rect mirrorViewport;
        boolean compositorWallpaper;
        ShellHomeIcons homeIcons;
        Rect homeViewport;
        boolean homeIconEndpoint; // Shell only: final HOME pose submitted, no early reveal.
        final java.util.LinkedHashSet<String> hiddenIconPackages = new java.util.LinkedHashSet<>();
        SurfaceControl blurLayer;
        BackdropBlur blur;
        Owned homeSurface;
        private record Icon(TransitionIcon artwork, float size, String app) {}
        final Map<Integer, Icon> returningIcons = new java.util.HashMap<>(); // Shell only
        final java.util.Set<Integer> iconRequests = new java.util.HashSet<>();
        volatile TaskCatalogue catalogue;
        volatile List<TaskCatalogue.Task> catalogueTasks;
        final java.util.Set<Integer> dismissedCatalogueTasks = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private boolean overviewSettled, browsing; // Main before dispatching Shell cleanup.
        private volatile boolean overviewSurfaceEndpoint;
        volatile List<Bundle> liveMetadata = List.of();
        volatile java.util.Set<Integer> catalogueIds = java.util.Set.of();
        final AtomicBoolean cataloguePublished = new AtomicBoolean();
        volatile boolean startPublished;
        final AtomicBoolean catalogueMutation = new AtomicBoolean();
        final java.util.Set<Integer> thumbnailRequests = java.util.concurrent.ConcurrentHashMap.newKeySet();
        boolean catalogueValid(int task) {
            return active == this && !done.get() && published && catalogueIds.contains(task) && eligible(false);
        }
        final dev.ioncher.bridge.IHistorySession historyCommands = new dev.ioncher.bridge.IHistorySession.Stub() {
            @Override public void finish(long token) {
                client.authenticateLauncher();
                if (token == id) main.post(() -> Session.this.finish(false));
            }
            @Override public void launchTask(long token, int task) {
                client.authenticateLauncher();
                if (token != id || !catalogueValid(task) || !catalogueMutation.compareAndSet(false, true)) return;
                client.worker(() -> {
                    try {
                        if (!catalogueValid(task) || catalogue.load().stream().noneMatch(t -> t.id() == task)) return;
                        main.post(() -> {
                            if (!catalogueValid(task)) return;
                            endReason = "catalogue-select";
                            Session.this.finish(true, () -> client.worker(() -> {
                                try {
                                    if (eligible(false) && catalogue.load().stream().anyMatch(t -> t.id() == task))
                                        catalogue.launch(task);
                                } catch (ReflectiveOperationException | RuntimeException error) {
                                    Log.w("IoncherHook", "Overview history resume failed", error);
                                }
                            }));
                        });
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        Log.w("IoncherHook", "Overview history selection refused", error);
                    } finally { catalogueMutation.set(false); }
                });
            }
            @Override public void dismissTask(long token, int task) {
                client.authenticateLauncher();
                if (token != id || !catalogueValid(task) || liveMetadata.stream().anyMatch(t -> t.getInt("taskId") == task) ||
                    !catalogueMutation.compareAndSet(false, true)) return;
                client.worker(() -> {
                    try {
                        if (catalogueValid(task) && catalogue.load().stream().anyMatch(t -> t.id() == task) && catalogue.remove(task)) {
                            dismissedCatalogueTasks.add(task);
                            main.post(() -> {
                                if (!catalogueValid(task)) return;
                                var updated = new java.util.HashSet<>(catalogueIds); updated.remove(task);
                                catalogueIds = java.util.Set.copyOf(updated);
                                client.recentsTaskRemoved(id, task);
                            });
                        }
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        Log.w("IoncherHook", "Overview history dismissal refused", error);
                    } finally { catalogueMutation.set(false); }
                });
            }
            @Override public void requestThumbnail(long token, int task, dev.ioncher.bridge.ITaskThumbnail callback) {
                client.authenticateLauncher();
                if (token != id || callback == null || !catalogueValid(task) || !thumbnailRequests.add(task)) return;
                client.snapshot(() -> {
                    android.graphics.Bitmap image = null;
                    try {
                        if (!catalogueValid(task)) return;
                        if (catalogue.load().stream().anyMatch(t -> t.id() == task)) image = catalogue.thumbnail(task);
                        if (catalogueValid(task)) callback.thumbnail(id, task, image);
                    } catch (ReflectiveOperationException | android.os.RemoteException | RuntimeException error) {
                        Log.w("IoncherHook", "Overview thumbnail unavailable", error);
                    } finally {
                        thumbnailRequests.remove(task);
                        if (image != null) image.recycle();
                    }
                });
            }
        };
        void loadCatalogue() {
            client.worker(() -> {
                try {
                    TaskCatalogue source = new TaskCatalogue(context);
                    List<TaskCatalogue.Task> loaded = source.load();
                    if (done.get()) return;
                    catalogue = source; catalogueTasks = loaded;
                    main.post(this::publishCatalogue);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    Log.w("IoncherHook", "Live overview history unavailable; live tasks retained", error);
                }
            });
        }
        void publishCatalogue() {
            if (done.get() || !startPublished || catalogueTasks == null || !cataloguePublished.compareAndSet(false, true)) return;
            List<Bundle> entries = new ArrayList<>(liveMetadata);
            var ids = new java.util.HashSet<Integer>();
            for (Bundle task : entries) ids.add(task.getInt("taskId"));
            for (TaskCatalogue.Task task : catalogueTasks) {
                if (entries.size() >= TaskCatalogue.LIMIT) break;
                if (!dismissedCatalogueTasks.contains(task.id()) && ids.add(task.id())) entries.add(task.bundle());
            }
            catalogueIds = java.util.Set.copyOf(ids);
            client.recentsCatalogue(id, entries.toArray(Bundle[]::new), historyCommands);
            adoptSettledOverview();
        }
        private void adoptSettledOverview() {
            var source = catalogue;
            var tasks = catalogueTasks;
            if (!overviewSettled || !overviewSurfaceEndpoint || !cataloguePublished.get() ||
                active != this || done.get() || destination != Protocol.GESTURE_RECENTS || shellOwnsMotion ||
                source == null || tasks == null || !eligible(false)) return;
            browsing = true;
            endReason = "overview-settled";
            finish(true);
        }
        // Shell-thread release pose. Wallpaper follows the card travel; blur stays until
        // the overview window has drawn and can take over.
        private float overviewStartBlur, overviewStartInset;
        private long visualFrameSequence; // Shell executor only.
        private record VisualFrame(int[] ids, android.graphics.RectF[] bounds, float[] alpha,
                                   float[] radius, float depth, float backdrop, float wallpaperInset, int destination,
                                   float overviewTravel, float overviewBlend, dev.ioncher.bridge.IFrameCommit committed) {}
        private VisualFrame pendingFrame;
        private boolean frameQueued;
        Object controller;
        Class<?> controllerType;
        Method finish;
        Method focus;
        boolean focusRequested;
        float progress;
        float velocity, horizontal;
        volatile int destination = Protocol.GESTURE_DRAG;
        volatile boolean published;
        String endReason = "pending";
        final Runnable timeout = () -> { endReason = "watchdog"; finish(false); };
        final IRecentsSession commands = new IRecentsSession.Stub() {
            @Override public void frame(long sessionId, int[] ids, android.graphics.RectF[] bounds,
                                        float[] alpha, float[] radius, float depth, int destination,
                                        float overviewTravel, float overviewBlend, dev.ioncher.bridge.IFrameCommit committed) {
                client.authenticateLauncher();
                if (ids == null || bounds == null || alpha == null || radius == null ||
                    ids.length < 1 || ids.length > 32 || bounds.length != ids.length ||
                    alpha.length != ids.length || radius.length != ids.length ||
                    destination < Protocol.GESTURE_DRAG || destination > Protocol.GESTURE_CANCEL)
                    throw new IllegalArgumentException("Invalid recents frame");
                SurfaceFrames.validateOverview(destination, overviewTravel, overviewBlend);
                java.util.HashSet<Integer> unique = new java.util.HashSet<>();
                for (int i = 0; i < ids.length; i++) {
                    if (!unique.add(ids[i])) throw new IllegalArgumentException("Duplicate task");
                    SurfaceFrames.validate(bounds[i], alpha[i], depth, radius[i]);
                }
                if (sessionId == id) {
                    if (destination == Protocol.GESTURE_HOME) main.post(() -> {
                        if (!done.get() && Session.this.destination != Protocol.GESTURE_HOME) {
                            if (pipTask) { platformHome(); return; }
                            Session.this.destination = Protocol.GESTURE_HOME;
                            progress(progress);
                        }
                    });
                    if (!shellOwnsMotion)
                        applyFrame(ids, bounds, alpha, radius, depth, destination, overviewTravel, overviewBlend, committed);
                }
            }
            @Override public void finish(long sessionId, boolean home) {
                client.authenticateLauncher();
                if (sessionId == id && !shellOwnsMotion) main.post(() -> {
                    endReason = "client-finish";
                    Session.this.finish(home);
                });
            }
            @Override public void overviewSettled(long sessionId) {
                client.authenticateLauncher();
                if (sessionId != id) return;
                main.post(() -> {
                    if (!overviewSurfaceEndpoint || destination != Protocol.GESTURE_RECENTS) return;
                    overviewSettled = true;
                    adoptSettledOverview();
                });
            }
            @Override public void launchTask(long sessionId, int taskId) {
                client.authenticateLauncher();
                if (sessionId != id) return;
                main.post(() -> {
                    if (!taskIds.contains(taskId) || done.get()) return;
                    endReason = "task-select";
                    if (taskId == (joinedLaunch ? foregroundTask : taskIds.get(0))) {
                        Session.this.finish(false);
                        return;
                    }
                    // Finish back to the pausing app first, then enqueue only the selected task.
                    // Going HOME before startActivityFromRecents flashes the workspace and can
                    // make two task leashes compete for focus.
                    Session.this.finish(false, () -> client.worker(() -> {
                        try {
                            Class<?> atm = Class.forName("android.app.ActivityTaskManager");
                            Object service = atm.getMethod("getService").invoke(null);
                            Class.forName("android.app.IActivityTaskManager")
                                .getMethod("startActivityFromRecents", int.class, Bundle.class)
                                .invoke(service, taskId,
                                    android.app.ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle());
                        } catch (Throwable error) { Log.w("IoncherHook", "Task resume failed", error); }
                    }));
                });
            }
        };
        final List<Integer> taskIds = new ArrayList<>();
        final List<ComponentName> taskComponents = new java.util.concurrent.CopyOnWriteArrayList<>();
        final Binder runner = new Binder();
        Session(long id) { this.id = id; }
        void drainInput() {
            synchronized (this) {
                inputQueued = false;
                progress = pendingProgress;
                velocity = pendingVelocity;
                horizontal = pendingHorizontal;
            }
            if (active != this || done.get()) return;
            if (pipTask && destination == Protocol.GESTURE_HOME) {
                platformHome(); return;
            }
            if (platformGesture) {
                if (destination == Protocol.GESTURE_DRAG) return;
                if (destination == Protocol.GESTURE_CANCEL) { finish(false); return; }
                platformGesture = false;
                start();
                return;
            }
            if (localMotion != null && shellOwnsMotion) localMotion.input(progress, destination, velocity, horizontal);
            progress(progress);
        }
        synchronized void applyFrame(int[] ids, android.graphics.RectF[] bounds, float[] alpha,
                                     float[] radius, float depth, int destination, float overviewTravel,
                                     float overviewBlend, dev.ioncher.bridge.IFrameCommit committed) {
            if (done.get()) return;
            if (pendingFrame != null && pendingFrame.committed() != null) return;
            android.graphics.RectF[] copy = new android.graphics.RectF[bounds.length];
            for (int i = 0; i < bounds.length; i++) copy[i] = new android.graphics.RectF(bounds[i]);
            float peak = destination == Protocol.GESTURE_HOME ? settings.closingInset() : settings.openingInset();
            pendingFrame = new VisualFrame(ids.clone(), copy, alpha.clone(), radius.clone(), depth,
                Float.NaN, peak * depth, destination, overviewTravel, overviewBlend, committed);
            if (frameQueued) return;
            frameQueued = true;
            access.executor.execute(this::drainFrame);
        }
        private void drainFrame() {
            VisualFrame frame;
            synchronized (this) {
                frameQueued = false; frame = pendingFrame; pendingFrame = null;
            }
            if (frame != null) renderFrame(frame);
        }
        // Called synchronously from Shell's Choreographer. Its reusable arrays stay on
        // this looper: copying them and requeueing used to put each frame behind Shell work.
        private void localFrame(int[] ids, android.graphics.RectF[] bounds, float[] alpha,
                                float[] radius, float depth, int destination,
                                dev.ioncher.bridge.IFrameCommit committed) {
            if (!shellOwnsMotion) return;
            // The release frame carries the same backdrop as the drag. Launcher
            // overview frames take over from these exact presented values.
            boolean homeFlow = destination == Protocol.GESTURE_DRAG || destination == Protocol.GESTURE_HOME ||
                destination == Protocol.GESTURE_RECENTS ||
                (destination == Protocol.GESTURE_CANCEL && (joinedLaunch || localMotion.reopening()));
            float backdrop = homeFlow ? localMotion.backdrop() : Float.NaN;
            float inset = homeFlow ? localMotion.wallpaperInset() : settings.openingInset() * depth;
            if (destination == Protocol.GESTURE_RECENTS) { overviewStartBlur = backdrop; overviewStartInset = inset; }
            renderFrame(new VisualFrame(ids, bounds, alpha, radius, depth, backdrop, inset, destination, 0f, 0f, committed));
        }
        private void renderFrame(VisualFrame frame) {
            if (done.get()) return;
            try {
                float d = frame.depth();
                long now = SystemClock.uptimeMillis();
                if (!Float.isFinite(lastDepth) || Math.abs(lastDepth - d) >= .012f || now - depthSentAt >= 32) {
                    lastDepth = d; touchDepth = d; depthSentAt = now; client.recentsDepth(id, d, joinedLaunch);
                }
                boolean overview = frame.destination() == Protocol.GESTURE_RECENTS;
                float blurOpacity = overview ? overviewStartBlur * (1f - frame.overviewBlend()) : frame.backdrop();
                boolean sharedBackdrop = Float.isFinite(blurOpacity);
                float wallpaperInset = overview ? WallpaperZoom.overviewInset(overviewStartInset, frame.overviewTravel())
                    : frame.wallpaperInset();
                if (corners == null) corners = SurfaceControlMethods.transaction(
                    "setCornerRadius", SurfaceControl.class, float.class);
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    if (homeSurface != null && homeSurface.wrapper().isValid()) {
                        // Only the opening-to-gesture blend carries desktop retreat. Overview stays 1:1.
                        float homeDepth = shellOwnsMotion && localMotion != null ? localMotion.homeDepth() : 0f;
                        homeFrame(tx, homeDepth);
                        if (homeIcons != null) homeIcons.frame(tx, homeSurface.wrapper(), 1f - .18f * homeDepth);
                    }
                    for (int i = 0; i < frame.ids().length; i++) {
                        int index = taskIds.indexOf(frame.ids()[i]);
                        if (index < 0 || index >= surfaces.size()) throw new IllegalArgumentException("Unknown task");
                        Owned owned = surfaces.get(index);
                        Rect source = taskBounds.get(index);
                        Icon icon = returningIcons.get(frame.ids()[i]);
                        boolean animateArtwork = frame.destination() != Protocol.GESTURE_RECENTS &&
                            (sharedBackdrop || frame.destination() == Protocol.GESTURE_HOME || joinedLaunch);
                        boolean artworkReady = icon != null && (homeIcons == null || homeIcons.canReplaceIcon(icon.app()));
                        float appAlpha = animateArtwork && !artworkReady ? 1f : frame.alpha()[i];
                        if (owned.wrapper().isValid()) SurfaceFrames.apply(tx, owned.wrapper(), source,
                            frame.bounds()[i], appAlpha, frame.radius()[i], source.left, source.top, corners);
                        if (owned.parent().isValid()) {
                            int rank = joinedLaunch && localMotion != null ? 132 + localMotion.layer(frame.ids()[i]) : 100 - index;
                            if (!joinedLaunch && frame.destination() == Protocol.GESTURE_CANCEL && frame.alpha()[i] == 1f) rank = 101;
                            tx.setLayer(owned.parent(), 100 + rank);
                        }
                        if (icon != null)
                            icon.artwork().frame(tx, frame.bounds()[i],
                                animateArtwork && artworkReady ? 1f - frame.alpha()[i] : 0f,
                                source.left, source.top, icon.size());
                    }
                    compositorWallpaper = false;
                    for (Backdrop backdrop : wallpapers) {
                        if (!backdrop.surface().wrapper().isValid()) continue;
                        wallpaperFrame(tx, backdrop, wallpaperInset);
                        compositorWallpaper = true;
                    }
                    if (wallpaperMirror != null)
                        compositorWallpaper = wallpaperMirror.frame(tx, mirrorViewport, wallpaperInset);
                    client.wallpaperInset(compositorWallpaper ? 0f : wallpaperInset);
                    if (blurLayer != null && blurLayer.isValid() && sharedBackdrop) {
                        tx.setLayer(blurLayer, 1);
                        blur.applyOpacity(tx, blurLayer, blurOpacity);
                    } else if (blurLayer != null && blurLayer.isValid()) {
                        int front = taskIds.indexOf(joinedLaunch ? foregroundTask : taskIds.get(0));
                        if (front < 0) front = 0;
                        int sample = 0;
                        for (int i = 0; i < frame.ids().length; i++)
                            if (frame.ids()[i] == taskIds.get(front)) sample = i;
                        Rect target = iconBounds.get(taskIds.get(front));
                        float iconSize = target == null ? taskBounds.get(front).width() * .16f : Math.min(target.width(), target.height());
                        float size = Math.min(frame.bounds()[sample].width(), frame.bounds()[sample].height());
                        float strength = gestureBackdrop.frame(frame.destination(), d, size, iconSize, joinedLaunch);
                        tx.setLayer(blurLayer, gestureBackdrop.layer());
                        blur.apply(tx, blurLayer, strength);
                    }
                    boolean overviewEndpoint = overview && !shellOwnsMotion && frame.committed() != null &&
                        frame.overviewBlend() == 1f && frame.ids().length == taskIds.size();
                    if (overviewEndpoint) {
                        for (float opacity : frame.alpha()) if (opacity != 0f) overviewEndpoint = false;
                    }
                    final boolean settled = overviewEndpoint;
                    long sequence = ++visualFrameSequence;
                    overviewSurfaceEndpoint = false;
                    if (frame.committed() != null) tx.addTransactionCommittedListener(access.executor, () -> {
                        if (done.get()) return;
                        if (settled && sequence == visualFrameSequence && destination == Protocol.GESTURE_RECENTS)
                            overviewSurfaceEndpoint = true;
                        try { frame.committed().committed(id); }
                        catch (android.os.RemoteException error) { main.post(() -> finish(false)); }
                    });
                    tx.apply();
                    homeIconEndpoint = frame.committed() != null && frame.destination() == Protocol.GESTURE_HOME;
                    if (!firstSurface) {
                        firstSurface = true;
                        Log.i("IoncherHook", "First recents surface frame: admissionMs=" +
                            (SystemClock.uptimeMillis() - admittedAt) + ", downToFrameMs=" +
                            (gestureDownAt > 0 ? SystemClock.uptimeMillis() - gestureDownAt : -1) +
                            ", shellMotion=" + shellOwnsMotion + ", targetReadyToFrameMs=" +
                            (now - targetsReadyAt) + ", inputQueueToFrameMs=" +
                            (inputQueuedAt > 0 ? now - inputQueuedAt : -1));
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Recents visual frame unavailable; cancelling", error);
                main.post(() -> finish(false));
            }
        }
        Object prepareRunner() throws ReflectiveOperationException {
                Class<?> listener = Class.forName("android.view.IRecentsAnimationRunner");
                Object proxy = Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[]{listener},
                    (object, method, args) -> {
                        switch (method.getName()) {
                            case "asBinder": return runner;
                            case "onAnimationStart":
                                access.execute(() -> started(args[0], (Object[]) args[1],
                                    (Object[]) args[2]));
                                break;
                            case "onAnimationCanceled":
                                shellCancelled.set(true);
                                main.post(this::cancelled);
                                break;
                            case "onTasksAppeared":
                                access.execute(() -> appeared((Object[]) args[0])); break;
                            case "toString": return "IoncherRecentsRunner";
                            case "hashCode": return System.identityHashCode(object);
                            case "equals": return object == args[0];
                            default: break;
                        }
                        return null;
                    });
                // Same-process Shell receives a typed interface; no hard-coded AIDL transaction
                // numbers or version-dependent Parcel layouts, and no copied platform stubs.
                runner.attachInterface((android.os.IInterface) proxy, descriptor);
                return proxy;
        }
        void appeared(Object[] targets) {
            try {
                if (done.get() || !shellOwnsMotion || localMotion == null ||
                    targets == null || targets.length < 1 || targets.length > 8 || !eligible(false))
                    throw new IllegalStateException("Unsolicited opening task");
                Object target = null;
                ActivityManager.RunningTaskInfo info = null;
                LaunchJoin pending = null;
                long now = SystemClock.uptimeMillis();
                for (Object candidate : targets) {
                    var task = (ActivityManager.RunningTaskInfo) field(candidate, "taskInfo");
                    if (task == null || task.baseActivity == null) throw new IllegalStateException("Opening task missing");
                    Object configuration = field(candidate, "windowConfiguration");
                    int type = (Integer) configuration.getClass().getMethod("getActivityType").invoke(configuration);
                    if (type == 2 && Protocol.LAUNCHER_PACKAGE.equals(task.baseActivity.getPackageName())) continue;
                    LaunchJoin request = launchJoins.values().stream().filter(value -> value.matches(task, now))
                        .min(java.util.Comparator.comparingLong(LaunchJoin::uptime)).orElse(null);
                    if (request == null || target != null) throw new IllegalStateException("Ambiguous opening tasks");
                    target = candidate; info = task; pending = request;
                }
                if (pending == null) return; // Shell only reported HOME, no app to adopt yet.
                Object window = field(target, "windowConfiguration");
                int task = (Integer) field(target, "taskId");
                if ((Integer) field(info, "userId") != 0 ||
                    (Integer) window.getClass().getMethod("getWindowingMode").invoke(window) != 1 ||
                    (Integer) window.getClass().getMethod("getActivityType").invoke(window) != 1)
                    throw new IllegalStateException("Opening task identity mismatch");
                if (PipTaskPolicy.platformHome(context, info))
                    throw new IllegalStateException("Configured PiP opening retains platform transition");
                SurfaceControl parent = (SurfaceControl) field(target, "leash");
                SurfaceControl original = originalLeash((Map<?, ?>) privateField(controller, "mLeashMap"), parent);
                Rect source = (Rect) field(target, "screenSpaceBounds");
                Rect display = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                if (task < 0 || (Integer) field(info, "displayId") != 0 ||
                    original == null || !original.isValid() || sameSurface(original, parent) || source.isEmpty() ||
                    source.width() > 16384 || source.height() > 16384 || !display.contains(source))
                    throw new IllegalStateException("Opening task surface unavailable");
                Bundle input = new Bundle();
                input.putInt("taskId", task); input.putParcelable("bounds", new Rect(source));
                input.putParcelable("icon", pending.icon());
                int existing = taskIds.indexOf(task);
                Owned owned;
                if (existing >= 0) {
                    Owned previous = surfaces.get(existing);
                    if (!source.equals(taskBounds.get(existing))) throw new IllegalStateException("Reused task bounds changed");
                    owned = adoptTaskSurface(previous, original, parent, source, task);
                    surfaces.set(existing, owned);
                } else {
                    owned = wrap(original, parent, "Ioncher joined launch", 0f);
                    surfaces.add(owned); taskBounds.add(new Rect(source)); taskIds.add(task);
                }
                if (hiddenIconPackages.add(info.baseActivity.getPackageName()) && homeIcons != null)
                    homeIcons.extend(hiddenIconPackages.toArray(String[]::new));
                iconBounds.put(task, new Rect(pending.icon()));
                if (!localMotion.join(input, System.nanoTime())) throw new IllegalStateException("Opening motion expired");
                if (existing < 0) {
                    Bundle metadata = new Bundle();
                    metadata.putInt("taskId", task); metadata.putString("package", info.baseActivity.getPackageName());
                    metadata.putParcelable("bounds", new Rect(source)); metadata.putBoolean("live", true);
                    var updated = new ArrayList<>(liveMetadata); updated.add(metadata); liveMetadata = List.copyOf(updated);
                }
                if (iconRequests.add(task)) prepareIcon(info.baseActivity.getPackageName(), parent, task,
                    Math.min(pending.icon().width(), pending.icon().height()));
                joinedLaunch = true;
                launchJoins.remove(pending.uptime());
                client.consumeLaunchTicket(pending.uptime());
                foregroundTask = task;
                var orderedMetadata = new ArrayList<>(liveMetadata);
                orderedMetadata.sort(java.util.Comparator.comparingInt(t -> t.getInt("taskId") == task ? 0 : 1));
                liveMetadata = List.copyOf(orderedMetadata);
                taskComponents.clear(); taskComponents.add(info.baseActivity);
                if (info.topActivity != null) taskComponents.add(info.topActivity);
                destination = Protocol.GESTURE_CANCEL;
                lastDepth = Float.NaN;
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    tx.setVisibility(parent, true).setScale(parent, 1f, 1f)
                        .setPosition(parent, source.left, source.top).setAlpha(parent, 1f);
                    tx.apply();
                }
                localMotion.presentJoin();
                Log.i("IoncherHook", "Opening task joined live HOME return");
            } catch (Exception error) {
                Log.w("IoncherHook", "Opening task join rejected; Shell finishes the switch", error);
                finish(false);
            }
        }
        private Owned adoptTaskSurface(Owned previous, SurfaceControl app, SurfaceControl parent,
                                       Rect source, int task) throws Exception {
            if (sameSurface(previous.app(), app) && sameSurface(previous.parent(), parent)) return previous;
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                if (!sameSurface(previous.app(), app) && previous.app().isValid() && previous.parent().isValid()) {
                    if (sameSurface(previous.parent(), parent))
                        throw new IllegalStateException("Replacement must have its own Shell parent");
                    tx.reparent(previous.app(), previous.parent()).setVisibility(previous.parent(), false);
                }
                tx.reparent(previous.wrapper(), parent).reparent(app, previous.wrapper())
                    .setPosition(app, 0, 0).setScale(app, 1f, 1f).setAlpha(app, 1f).setVisibility(app, true)
                    .setPosition(parent, source.left, source.top).setScale(parent, 1f, 1f);
                Icon icon = returningIcons.get(task);
                if (icon != null) tx.reparent(icon.artwork().layer, parent).setLayer(icon.artwork().layer, -1);
                tx.apply();
            }
            return new Owned(app, parent, previous.wrapper());
        }
        PendingIntent homeIntent() {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(new ComponentName(Protocol.LAUNCHER_PACKAGE, "dev.ioncher.launcher.HomeActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("ioncher_recents_session", id);
            return PendingIntent.getActivity(context, 0x494F, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        boolean installHandoff(GestureHandoff inherited) {
            if (done.get()) return false;
            try {
                if (inherited.hasMotion()) access.handoff(runner, inherited);
                handoff = inherited;
                wallpaperAdopted = inherited.hasMotion();
                return true;
            } catch (RuntimeException error) {
                Log.w("IoncherHook", "Gesture handoff unavailable; retaining Shell recovery", error);
                return false;
            }
        }
        void start() {
            if (platformGesture) return;
            Log.i("IoncherHook", "Requesting interactive Shell recents transition");
            if (access.parallelReady() && client.canOverlapGesture(platformOrigin)) {
                client.warmWallpaper();
                requestRecents(true);
            } else client.beforeGesture(access.poseReady(), inherited -> {
                if (installHandoff(inherited)) requestRecents(false);
                else {
                    if (inherited.hasMotion()) client.wallpaperInset(0f);
                    inherited.restore();
                    main.post(() -> finish(false));
                }
            });
            // Catalogue/thumbnail IPC is optional UI work, not a prerequisite for motion.
            loadCatalogue();
        }
        private void requestRecents(boolean parallel) {
            access.start(this::homeIntent, runner, () -> !done.get(), token -> {
                if (parallel && !done.get() && !published) parallelToken = token;
            }, error -> {
                Log.w("IoncherHook", "Shell recents start failed; stock retained", error);
                main.post(() -> finish(false));
            });
        }
        private void homeFrame(SurfaceControl.Transaction tx, float depth) {
            float scale = 1f - .12f * depth;
            tx.setScale(homeSurface.wrapper(), scale, scale).setPosition(homeSurface.wrapper(),
                homeViewport.width() * (1f - scale) / 2, homeViewport.height() * (1f - scale) / 2);
        }
        void wallpaperFrame(SurfaceControl.Transaction tx, Backdrop wallpaper, float inset) {
            WallpaperZoom.apply(tx, wallpaper.surface().wrapper(), inset, 0f, 0f,
                wallpaper.centerX(), wallpaper.centerY());
        }
        void started(Object control, Object[] apps, Object[] wallpaperTargets) {
            try {
                boolean awaitingWindow = parallelToken != null;
                parallelToken = null;
                float initialBackdrop = handoff.backdropDepth();
                float initialHomeDepth = handoff.hasMotion() ? initialBackdrop : 0f;
                float initialInset = handoff.hasMotion() ? handoff.wallpaperInset() : settings.closingInset();
                float backdropSpeed = handoff.backdropSpeed(), insetSpeed = handoff.insetSpeed();
                controllerType = Class.forName("android.view.IRecentsAnimationController");
                controller = control;
                finish = controllerType.getMethod("finish", boolean.class, boolean.class);
                focus = controllerType.getMethod("setInputConsumerEnabled", boolean.class);
                if (done.get() || shellCancelled.get()) {
                    // The queued finish either cancels this pending runner or finishes this
                    // controller. Do not steal its completion claim from a late callback.
                    return;
                }
                // An OEM can put the request on a separate track instead of offering a merge.
                // There must never be two writers for the same task or HOME surfaces.
                if (awaitingWindow && client.windowAnimating() && !wallpaperAdopted) {
                    finish(false);
                    return;
                }
                Map<?, ?> leashMap = (Map<?, ?>) privateField(controller, "mLeashMap");
                List<Bundle> tasks = new ArrayList<>();
                display = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                if (wallpaperTargets != null) {
                    if (wallpaperTargets.length > 8) throw new IllegalStateException("Too many wallpapers");
                    for (Object target : wallpaperTargets) {
                        SurfaceControl parent = (SurfaceControl) field(target, "leash");
                        SurfaceControl original = originalLeash(leashMap, parent);
                        // Shell sometimes returns the original wallpaper as its own animation
                        // target. Only wrap targets with a distinct disposable Shell parent.
                        if (original == null || sameSurface(original, parent)) continue;
                        Rect bounds = (Rect) field(target, "screenSpaceBounds");
                        if (bounds.isEmpty()) continue;
                        float x = display.exactCenterX() - bounds.left;
                        float y = display.exactCenterY() - bounds.top;
                        Owned backdrop = wrap(original, parent, "Ioncher recents wallpaper", initialInset, x, y);
                        wallpapers.add(new Backdrop(backdrop, x, y));
                    }
                }
                compositorWallpaper = !wallpapers.isEmpty();
                if (apps == null || apps.length > 32) throw new IllegalStateException("Unexpected targets");
                // Remote targets can contain opening and pausing windows in different orders.
                // Keep the foremost pausing task first in both geometry and completion policy.
                record Target(Object value, boolean closing, int order) {}
                List<Target> ordered = new ArrayList<>();
                for (Object app : apps) ordered.add(new Target(app, (Integer) field(app, "mode") == 1,
                    (Integer) field(app, "prefixOrderIndex")));
                ordered.sort(java.util.Comparator.comparing(Target::closing).reversed()
                    .thenComparing(java.util.Comparator.comparingInt(Target::order).reversed()));
                // The prior lease is still active. Reuse its committed icon-free buffer only
                // when it covers every destination that can be visible on the incoming HOME.
                boolean hiddenInCurrentBuffer = handoff.hasMotion();
                for (Target target : ordered) {
                    ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) field(target.value(), "taskInfo");
                    if (task != null && task.baseActivity != null) {
                        String app = task.baseActivity.getPackageName();
                        if (!Protocol.LAUNCHER_PACKAGE.equals(app) && client.iconTarget(app) != null && !handoff.keepsHidden(app))
                            hiddenInCurrentBuffer = false;
                    }
                }
                for (Target target : ordered) {
                    Object app = target.value();
                    SurfaceControl leash = (SurfaceControl) field(app, "leash");
                    Object window = field(app, "windowConfiguration");
                    int type = (Integer) window.getClass().getMethod("getActivityType").invoke(window);
                    int mode = (Integer) window.getClass().getMethod("getWindowingMode").invoke(window);
                    if (type == 2) {
                        SurfaceControl original = originalLeash(leashMap, leash);
                        if (original == null || sameSurface(original, leash))
                            throw new IllegalStateException("Unknown HOME leash");
                        homeSurface = wrap(original, leash, "Ioncher recents home");
                        var carried = handoff.takeLayers(original);
                        if (carried != null) {
                            blur = carried.blur(); blurLayer = carried.layer();
                            if (wallpapers.isEmpty()) wallpaperMirror = carried.mirror();
                            else if (carried.mirror() != null) carried.mirror().close();
                        }
                        // Opening HOME targets start transparent in Shell's temporary leash.
                        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                            if (blurLayer == null) {
                                Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
                                Object b = builder.getConstructor().newInstance();
                                builder.getMethod("setName", String.class).invoke(b, "Ioncher recents blur");
                                builder.getMethod("setParent", SurfaceControl.class).invoke(b, leash);
                                builder.getMethod("setEffectLayer").invoke(b);
                                blurLayer = (SurfaceControl) builder.getMethod("build").invoke(b);
                                Rect display = context.getSystemService(WindowManager.class)
                                    .getMaximumWindowMetrics().getBounds();
                                tx.setLayer(blurLayer, 1).setCrop(blurLayer,
                                    new Rect(0, 0, display.width(), display.height()))
                                    .setAlpha(blurLayer, 1f).setVisibility(blurLayer, true);
                                blur = new BackdropBlur(new Rect(0, 0, display.width(), display.height()),
                                    context.getResources().getDisplayMetrics().density, settings.blurOpacity());
                                blur.applyOpacity(tx, blurLayer, initialBackdrop);
                            } else tx.reparent(blurLayer, leash).setLayer(blurLayer, 1).setVisibility(blurLayer, true);
                            Rect bounds = (Rect) field(app, "screenSpaceBounds");
                            homeViewport = new Rect(0, 0, bounds.width(), bounds.height());
                            tx.setScale(original, 1f, 1f).setPosition(original, 0, 0).setAlpha(original, 1f);
                            tx.setScale(leash, 1f, 1f).setPosition(leash, bounds.left, bounds.top)
                                .setAlpha(leash, 1f).setVisibility(leash, true);
                            homeFrame(tx, initialHomeDepth);
                            if (wallpapers.isEmpty()) {
                                if (wallpaperMirror == null) wallpaperMirror = client.borrowWallpaperMirror();
                                if (wallpaperMirror != null) {
                                    mirrorViewport = new Rect(0, 0, bounds.width(), bounds.height());
                                    compositorWallpaper = wallpaperMirror.attach(tx, leash, -2, mirrorViewport, initialInset);
                                    if (!compositorWallpaper) { wallpaperMirror.close(); wallpaperMirror = null; }
                                }
                            }
                            // The previous HOME buffer still contains the destination icons.
                            tx.setAlpha(homeSurface.wrapper(), hiddenInCurrentBuffer ? 1f - .18f * initialHomeDepth : 0f).apply();
                        }
                        continue;
                    }
                    if (mode != 1 || type != 1) throw new IllegalStateException("Non-fullscreen target");
                    ActivityManager.RunningTaskInfo info = (ActivityManager.RunningTaskInfo) field(app, "taskInfo");
                    if (info == null || info.baseActivity == null ||
                        Protocol.LAUNCHER_PACKAGE.equals(info.baseActivity.getPackageName())) continue;
                    Rect bounds = (Rect) field(app, "screenSpaceBounds");
                    Rect local = (Rect) field(app, "localBounds");
                    if (bounds.isEmpty()) throw new IllegalStateException("Empty target");
                    SurfaceControl taskLeash = originalLeash(leashMap, leash);
                    if (taskLeash == null || !taskLeash.isValid()) throw new IllegalStateException("Unknown app leash");
                    double[] inherited = handoff.claim((Integer) field(app, "taskId"), taskLeash);
                    Owned owned = wrap(taskLeash, leash, "Ioncher recents animation", inherited, bounds);
                    surfaces.add(owned);
                    taskBounds.add(new Rect(bounds));
                    Bundle task = new Bundle();
                    task.putInt("taskId", (Integer) field(app, "taskId"));
                    taskIds.add(task.getInt("taskId"));
                    task.putString("package", info.baseActivity.getPackageName());
                    // Only the front live task can be resumed by reversing this controller.
                    if (taskIds.size() == 1) {
                        taskComponents.add(info.baseActivity);
                        if (info.topActivity != null) taskComponents.add(info.topActivity);
                    }
                    int taskId = task.getInt("taskId");
                    Rect icon = handoff.iconBounds(taskId);
                    if (icon == null) icon = client.iconTarget(info.baseActivity.getPackageName());
                    if (icon != null) {
                        hiddenIconPackages.add(info.baseActivity.getPackageName());
                        task.putParcelable("icon", icon);
                        iconBounds.put(taskId, new Rect(icon));
                        float size = Math.min(icon.width(), icon.height());
                        TransitionIcon artwork = handoff.takeArtwork(taskId, leash, bounds, inherited);
                        if (artwork != null) returningIcons.put(taskId, new Icon(artwork, size, info.baseActivity.getPackageName()));
                        if (iconRequests.add(taskId) && artwork == null)
                            prepareIcon(info.baseActivity.getPackageName(), leash, taskId, size);
                    }
                    task.putParcelable("bounds", new Rect(bounds));
                    if (inherited != null) task.putDoubleArray("motion", inherited);
                    task.putParcelable("local", new Rect(0, 0, local.width(), local.height()));
                    task.putParcelable("leash", owned.wrapper());
                    tasks.add(task);
                }
                access.clearHandoff(runner);
                if (tasks.isEmpty() || !client.canRecents()) throw new IllegalStateException("No eligible app");
                homeIcons = new ShellHomeIcons(client, id, true, true, access.executor,
                    () -> main.post(() -> finish(false)));
                homeIcons.hide(hiddenIconPackages.toArray(String[]::new), hiddenInCurrentBuffer);
                // Enqueue the incoming hide before dropping the outgoing icon leases.
                handoff.restoreUnclaimed();
                corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
                shellOwnsMotion = true;
                localMotion = new ShellRecentsMotion(tasks, initialBackdrop, initialInset, backdropSpeed, insetSpeed, settings,
                    new ShellRecentsMotion.Output() {
                    @Override public void frame(int[] ids, android.graphics.RectF[] bounds, float[] alpha,
                            float[] radius, float depth, int destination, dev.ioncher.bridge.IFrameCommit commit) {
                        localFrame(ids, bounds, alpha, radius, depth, destination, commit);
                    }
                    @Override public void takeover(Bundle[] poses, float value, int target, float speed, float offset) {
                        if (joinedLaunch) publishJoinedTargets(poses);
                        synchronized (Session.this) { shellOwnsMotion = false; }
                        client.recentsTakeover(id, poses, value, target, speed, offset);
                    }
                    @Override public void complete(boolean home) { main.post(() -> {
                        if (home && homeRequestedAt > 0)
                            Log.i("IoncherHook", "HOME gesture releaseToCommitMs=" +
                                (SystemClock.uptimeMillis() - homeRequestedAt));
                        if (shellOwnsMotion && !done.get()) {
                            endReason = home ? "shell-home-commit" : "shell-reopen-commit"; finish(home);
                        }
                    }); }
                    @Override public void failed() { main.post(() -> finish(false)); }
                });
                for (Bundle task : tasks) task.putBoolean("shellMotion", true);
                liveMetadata = tasks.stream().map(task -> {
                    Bundle metadata = new Bundle();
                    metadata.putInt("taskId", task.getInt("taskId"));
                    metadata.putString("package", task.getString("package"));
                    metadata.putParcelable("bounds", new Rect(task.getParcelable("bounds", Rect.class)));
                    metadata.putBoolean("live", true);
                    return metadata;
                }).toList();
                published = true;
                client.wallpaperInset(compositorWallpaper ? 0f : initialInset);
                main.removeCallbacks(timeout);
                main.postDelayed(timeout, 15000);
                client.recentsStarted(id, tasks.toArray(new Bundle[0]), commands);
                startPublished = true;
                main.post(this::publishCatalogue);
                // Apply already-delivered input now, before waiting for a later vsync.
                targetsReadyAt = SystemClock.uptimeMillis();
                synchronized (this) {
                    progress = pendingProgress; velocity = pendingVelocity; horizontal = pendingHorizontal;
                    localMotion.input(progress, destination, velocity, horizontal);
                }
                client.recentsProgress(id, progress, destination, velocity, horizontal);
                Log.i("IoncherHook", "Interactive recents published with Shell motion: " + tasks.size() + " task(s)");
            } catch (Throwable error) {
                Log.w("IoncherHook", "Recents target rejected; returning to app", error);
                finish(false);
            }
        }
        void publishJoinedTargets(Bundle[] poses) {
            List<Bundle> targets = new ArrayList<>();
            for (Bundle metadata : liveMetadata) {
                int task = metadata.getInt("taskId"), index = taskIds.indexOf(task);
                Bundle target = new Bundle(metadata);
                target.putParcelable("leash", surfaces.get(index).wrapper());
                target.putParcelable("icon", client.iconTarget(metadata.getString("package")));
                target.putBoolean("shellMotion", true);
                for (Bundle pose : poses) if (pose.getInt("taskId") == task)
                    target.putDoubleArray("motion", pose.getDoubleArray("motion"));
                if (task == foregroundTask) targets.add(0, target); else targets.add(target);
            }
            client.recentsStarted(id, targets.toArray(Bundle[]::new), commands);
            cataloguePublished.set(false);
            main.post(this::publishCatalogue);
        }
        void prepareIcon(String app, SurfaceControl parent, int task, float size) {
            android.graphics.Bitmap image = client.iconArtwork(app);
            android.os.Parcel parcel = android.os.Parcel.obtain();
            SurfaceControl copy;
            try {
                parent.writeToParcel(parcel, 0); parcel.setDataPosition(0);
                copy = SurfaceControl.CREATOR.createFromParcel(parcel);
            } finally { parcel.recycle(); }
            client.artwork(() -> {
                TransitionIcon prepared = null;
                try { if (!done.get() && copy.isValid()) prepared = TransitionIcon.create(image, copy); }
                catch (Exception unavailable) { Log.w("IoncherHook", "Recents icon unavailable", unavailable); }
                finally { copy.release(); }
                TransitionIcon artwork = prepared;
                if (artwork == null) return;
                access.executor.execute(() -> {
                    if (done.get()) {
                        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) { artwork.remove(tx); tx.apply(); }
                        catch (ReflectiveOperationException | RuntimeException error) {
                            Log.w("IoncherHook", "Late artwork cleanup failed", error);
                        } finally { artwork.layer.release(); }
                    } else {
                        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                            tx.setLayer(artwork.layer, -1).setAlpha(artwork.layer, 0f).apply();
                            returningIcons.put(task, new Icon(artwork, size, app));
                        } catch (RuntimeException error) { artwork.layer.release(); }
                    }
                });
            });
        }
        Owned wrap(SurfaceControl original, SurfaceControl parent, String name) throws Exception {
            return wrap(original, parent, name, null, null);
        }
        Owned wrap(SurfaceControl original, SurfaceControl parent, String name, float alpha) throws Exception {
            return wrap(original, parent, name, null, null, 0f, 0f, 0f, alpha);
        }
        Owned wrap(SurfaceControl original, SurfaceControl parent, String name, float inset, float centerX, float centerY)
                throws Exception {
            return wrap(original, parent, name, null, null, inset, centerX, centerY, 1f);
        }
        Owned wrap(SurfaceControl original, SurfaceControl parent, String name, double[] pose, Rect bounds)
                throws Exception {
            return wrap(original, parent, name, pose, bounds, 0f, 0f, 0f, 1f);
        }
        private Owned wrap(SurfaceControl original, SurfaceControl parent, String name, double[] pose,
                           Rect bounds, float inset, float centerX, float centerY, float alpha) throws Exception {
            Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
            Object b = builder.getConstructor().newInstance();
            builder.getMethod("setName", String.class).invoke(b, name);
            builder.getMethod("setParent", SurfaceControl.class).invoke(b, parent);
            builder.getMethod("setContainerLayer").invoke(b);
            SurfaceControl wrapper = (SurfaceControl) builder.getMethod("build").invoke(b);
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                tx.reparent(original, wrapper).setPosition(wrapper, 0, 0).setVisibility(wrapper, true).setAlpha(wrapper, alpha);
                if (inset > 0f) WallpaperZoom.apply(tx, wrapper, inset, 0f, 0f, centerX, centerY);
                if (pose != null) {
                    Method corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
                    SurfaceFrames.apply(tx, wrapper, bounds, GestureHandoff.bounds(pose), (float) pose[8],
                        (float) pose[12], bounds.left, bounds.top, corners);
                    tx.setScale(original, 1f, 1f).setCrop(original, (Rect) null).setAlpha(original, 1f);
                    tx.setScale(parent, 1f, 1f).setPosition(parent, bounds.left, bounds.top)
                        .setAlpha(parent, 1f).setCrop(parent, (Rect) null);
                    corners.invoke(tx, original, 0f);
                    corners.invoke(tx, parent, 0f);
                }
                tx.apply();
            } catch (ReflectiveOperationException | RuntimeException failure) {
                try (SurfaceControl.Transaction reset = new SurfaceControl.Transaction()) {
                    if (original.isValid() && parent.isValid()) reset.reparent(original, parent);
                    SurfaceControlMethods.transaction("remove", SurfaceControl.class)
                        .invoke(reset, wrapper);
                    reset.apply();
                } catch (ReflectiveOperationException | RuntimeException cleanup) {
                    Log.w("IoncherHook", "Failed wrapper cleanup; Shell will finish", cleanup);
                } finally { wrapper.release(); }
                throw failure;
            }
            return new Owned(original, parent, wrapper);
        }
        boolean sameSurface(SurfaceControl a, SurfaceControl b) throws Exception {
            return (Boolean) SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class).invoke(a, b);
        }
        SurfaceControl originalLeash(Map<?, ?> leashMap, SurfaceControl parent) throws Exception {
            for (var entry : leashMap.entrySet())
                if (sameSurface(parent, (SurfaceControl) entry.getValue()))
                    return (SurfaceControl) entry.getKey();
            return null;
        }
        void progress(float value) {
            progress = Math.max(0, Math.min(1, value));
            if (published && !done.get()) {
                if (destination == Protocol.GESTURE_RECENTS) {
                    main.removeCallbacks(timeout);
                    main.postDelayed(timeout, 120000);
                }
                if ((destination == Protocol.GESTURE_RECENTS || destination == Protocol.GESTURE_HOME) && !focusRequested) {
                    focusRequested = true;
                    access.executor.execute(() -> {
                        if (done.get()) return;
                        try { focus.invoke(controller, true); }
                        catch (ReflectiveOperationException | RuntimeException error) {
                            Log.w("IoncherHook", "Overview focus unavailable; returning to app", error);
                            main.post(() -> finish(false));
                        }
                    });
                }
                client.recentsProgress(id, progress, destination, velocity, horizontal);
            }
        }
        void cancelled() {
            shellCancelled.set(true);
            done.set(true);
            resolveResume(false);
            if (!cancelCleanupQueued.compareAndSet(false, true)) return;
            endReason = "shell-cancel";
            access.executor.execute(() -> {
                controllerFinished.set(true);
                restore();
                main.post(() -> cleanup(true));
            });
        }
        void finish(boolean home) {
            finish(home, () -> {});
        }
        void finish(boolean home, Runnable after) {
            if (home && pipTask && !browsing) {
                finish(false, () -> { launchPlatformHome(platformOrigin); after.run(); });
                return;
            }
            if (!done.compareAndSet(false, true)) return;
            if (platformGesture && controller == null) {
                main.post(() -> { cleanup(true); if (!shellCancelled.get()) after.run(); });
                return;
            }
            resolveResume(!home && ("shell-reopen-commit".equals(endReason) ||
                "shell-reopen-fallback".equals(endReason)));
            access.executor.execute(() -> {
                if (home && homeIconEndpoint && homeIcons != null && !shellCancelled.get()) {
                    // done prevents further surface frames. Keep terminal artwork alive
                    // until the revealed HOME icon is submitted, then finish Shell once.
                    homeIcons.handoff(() -> finishOnShell(home, after));
                } else finishOnShell(home, after);
            });
        }
        void finishOnShell(boolean home, Runnable after) {
            // Cancellation can arrive while the HOME acknowledgement is in flight.
            if (cleaned.get() || shellCancelled.get()) return;
            restore(home);
            try {
                if (controller == null) {
                    // Before onAnimationStart there is no controller capability to finish.
                    // Cancel only our runner's pending controller, on the same Shell queue.
                    access.cancelPending(runner);
                    controllerFinished.set(true);
                } else if (!shellCancelled.get() && !finishController(home)) {
                    access.recoveryFailed();
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                // Keep admission occupied: releasing it here would let another request race
                // a Shell transition whose recovery has not been confirmed.
                Log.e("IoncherHook", "Pending recents recovery failed; adapter disabled", error);
                return;
            }
            // Shell's finish implementation enqueues its own cleanup. Keep subsequent task
            // launches behind that queue entry so they cannot race transition completion.
            access.executor.execute(() -> main.post(() -> {
                cleanup(!home || shellCancelled.get());
                if (!shellCancelled.get()) {
                    // NEW_TASK recents can leave an opening task on top even for toHome.
                    // Use an ordinary HOME launch after Shell cleanup; never mutate its
                    // private task lists or finish callback transaction behind its back.
                    if (home && joinedLaunch) client.worker(() -> {
                        try {
                            if (eligible(false)) context.startActivity(new Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .setComponent(new ComponentName(Protocol.LAUNCHER_PACKAGE,
                                    "dev.ioncher.launcher.HomeActivity"))
                                .putExtra("ioncher_recents_session", id)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    android.app.ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle());
                        } catch (RuntimeException error) { Log.w("IoncherHook", "Joined HOME resume failed", error); }
                    });
                    if (!browsing) after.run();
                }
            }));
        }
        boolean finishController(boolean home) {
            if (controller == null || finish == null) return false;
            if (!controllerFinished.compareAndSet(false, true)) return true;
            try { finish.invoke(controller, home, home && !browsing); return true; }
            catch (ReflectiveOperationException | RuntimeException error) {
                Log.e("IoncherHook", "Recents finish failed; admission remains blocked", error);
                return false;
            }
        }
        void restore() { restore(false); }
        void restore(boolean toHome) {
            if (localMotion != null) { localMotion.close(); localMotion = null; }
            hiddenIconPackages.clear();
            iconBounds.clear();
            shellOwnsMotion = false;
            parallelToken = null;
            access.clearHandoff(runner);
            handoff.restore();
            if (wallpaperMirror != null) { wallpaperMirror.close(); wallpaperMirror = null; }
            List<Owned> all = new ArrayList<>(surfaces);
            if (homeSurface != null) all.add(homeSurface);
            for (Backdrop backdrop : wallpapers) all.add(backdrop.surface());
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                Method remove = SurfaceControlMethods.transaction("remove", SurfaceControl.class);
                for (Owned owned : all) {
                    if (owned.app().isValid() && owned.parent().isValid())
                        tx.reparent(owned.app(), owned.parent());
                    // Hide only Shell's disposable leash before unwrapping a closed app. Setting
                    // alpha on the original app would persist after Shell's cleanup/task resume.
                    if ((toHome || (joinedLaunch && surfaces.contains(owned) &&
                        taskIds.get(surfaces.indexOf(owned)) != foregroundTask)) &&
                        surfaces.contains(owned) && owned.parent().isValid())
                        tx.setAlpha(owned.parent(), 0f);
                    if (owned.wrapper().isValid()) remove.invoke(tx, owned.wrapper());
                }
                if (blurLayer != null && blurLayer.isValid()) remove.invoke(tx, blurLayer);
                for (Icon icon : returningIcons.values()) icon.artwork().remove(tx);
                if (homeIcons != null) homeIcons.releaseAfter(tx);
                tx.apply();
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Recents layer restore failed", error);
            } finally {
                if (homeIcons != null) { homeIcons.releaseAfter(null); homeIcons = null; }
                for (Owned owned : all) owned.wrapper().release();
                if (blurLayer != null) { blurLayer.release(); blurLayer = null; }
                for (Icon icon : returningIcons.values()) icon.artwork().layer.release();
                returningIcons.clear();
                homeSurface = null;
                surfaces.clear();
                taskBounds.clear();
                wallpapers.clear();
            }
        }
        void cleanup(boolean cancelled) {
            if (!cleaned.compareAndSet(false, true)) return;
            if (published || wallpaperAdopted) {
                boolean reopened = !shellCancelled.get() && ("shell-reopen-commit".equals(endReason) ||
                    "shell-reopen-fallback".equals(endReason));
                client.wallpaperInset(reopened && !compositorWallpaper ? settings.openingInset() : 0f);
            }
            main.removeCallbacks(timeout);
            if (lifetime != null && inputDeath != null) lifetime.unlinkToDeath(inputDeath, 0);
            synchronized (InteractiveRecents.this) {
                if (active == this) active = null;
                if (active == null && !drainListeners.isEmpty()) {
                    List<Runnable> completed = new ArrayList<>(drainListeners);
                    drainListeners.clear();
                    for (Runnable listener : completed) main.post(listener);
                }
            }
            boolean adopted = false;
            try {
                if (published && browsing && !cancelled && active == null && catalogue != null && catalogueTasks != null) {
                    adopted = history.adopt(id, catalogue, catalogueTasks.stream()
                        .filter(task -> !dismissedCatalogueTasks.contains(task.id())).toList(), () -> eligible(false));
                }
            } finally {
                // A replacement event already consumes the launcher-side live session. A second
                // end could invalidate it before main dequeues the panel handoff.
                if (published && !adopted) client.recentsEnded(id, cancelled);
            }
            Log.i("IoncherHook", "Interactive recents completed; cancelled=" + cancelled +
                ", reason=" + endReason + ", releaseToCleanupMs=" +
                (homeRequestedAt > 0 ? SystemClock.uptimeMillis() - homeRequestedAt : -1));
        }
    }
    private static Object field(Object object, String name) throws ReflectiveOperationException {
        return object.getClass().getField(name).get(object);
    }
    private static Object privateField(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            try {
                var field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
            } catch (NoSuchFieldException ignored) { /* Check supertype. */ }
        }
        throw new NoSuchFieldException(name);
    }
}
