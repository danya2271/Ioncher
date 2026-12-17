package dev.ioncher.hook;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.IIoncherBridge;
import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.bridge.ILauncherAnimation;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.bridge.IQuickstepInput;
import dev.ioncher.bridge.IQuickstepControl;
import dev.ioncher.bridge.Protocol;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** All IPC runs on the worker, never on the Shell thread. */
final class BridgeClient implements ServiceConnection {
    private final Context context;
    private final Handler main;
    private final Handler worker;
    private Handler motionWorker, snapshotWorker, artworkWorker;
    private final String adapter;
    private volatile IIoncherBridge remote;
    private volatile boolean enabled = true;
    private volatile boolean animationEnabled;
    private volatile ILauncherAnimation animation;
    private volatile boolean recentsEnabled;
    private volatile boolean recentsClientReady;
    private volatile boolean standaloneRequested;
    private volatile boolean standaloneActive;
    private volatile IQuickstepControl quickstepControl;
    private volatile Runnable overviewAction = () -> {};
    private volatile java.util.function.BooleanSupplier recentsAvailable = () -> false;
    private volatile Runnable onDeath = () -> {};
    private final AtomicBoolean pending = new AtomicBoolean();
    private final AtomicLong sequence = new AtomicLong();
    private boolean bound;
    private int attempts;
    private boolean started;
    private IBinder.DeathRecipient death;
    private IQuickstepInput input;
    private volatile HomeTransitionController windows;
    private volatile int launcherUid = -1;
    private volatile InteractiveRecents interactive;
    void interactive(InteractiveRecents controller) { interactive = controller; }
    private final WallpaperDepth wallpaperDepth;
    private final WallpaperMirror wallpaperMirror;
    private volatile boolean wallpaperMirrorLifecycleReady;
    WallpaperMirror.Lease borrowWallpaperMirror() { return remote == null ? null : wallpaperMirror.acquire(); }
    void wallpaperInset(float inset) {
        if (remote != null) wallpaperDepth.frame(inset);
    }
    void windowController(HomeTransitionController controller) { windows = controller; }
    boolean windowAnimating() { HomeTransitionController controller = windows; return controller != null && controller.animating(); }
    boolean prepareOverview(int task, String app, android.graphics.Rect card, float radius, Runnable completed) {
        HomeTransitionController controller = windows;
        return controller != null && controller.prepareOverview(task, app, card, radius, completed);
    }
    void cancelOverview(Runnable owner) {
        HomeTransitionController controller = windows;
        if (controller != null) controller.cancelOverview(owner);
    }
    String iconKey(ActivityManager.RunningTaskInfo task) {
        HomeTransitionController controller = windows;
        return controller == null ? task.baseActivity.getPackageName() : controller.iconKey(task);
    }
    android.graphics.Rect iconTarget(String app) {
        HomeTransitionController controller = windows;
        return controller == null ? null : controller.iconTarget(app);
    }
    android.graphics.Bitmap iconArtwork(String app) {
        HomeTransitionController controller=windows;
        return controller==null?null:controller.iconArtwork(app);
    }
    private record Profile(long revision, AnimationSettings values) {}
    private final AtomicReference<Profile> profile = new AtomicReference<>(new Profile(0, AnimationSettings.DEFAULT));
    AnimationSettings animationSettings() { return profile.get().values(); }

    private void updateAnimationSettings(long revision, AnimationSettings values) {
        if (revision <= 0 || revision > android.os.SystemClock.elapsedRealtimeNanos())
            throw new IllegalArgumentException("Invalid animation profile revision");
        Profile update = new Profile(revision, values), previous;
        do {
            previous = profile.get();
            if (revision <= previous.revision()) return;
        } while (!profile.compareAndSet(previous, update));
    }
    private record HomeTile(String component, android.graphics.Rect bounds) {}
    private volatile java.util.List<HomeTile> homeTiles = java.util.List.of();
    String homeTileAt(float x, float y) {
        if (!canRecents()) return null;
        for (HomeTile tile : homeTiles) {
            var r = tile.bounds();
            if (x >= r.left && x < r.right && y >= r.top && y < r.bottom) return tile.component();
        }
        return null;
    }
    private final ISystemUiSession session = new ISystemUiSession.Stub() {
        @Override public void setHomeTapTargets(String[] components, android.graphics.Rect[] tiles) {
            authenticateLauncher();
            if (components == null || tiles == null || components.length != tiles.length || tiles.length > 128)
                throw new IllegalArgumentException("Invalid HOME tiles");
            var result = new java.util.ArrayList<HomeTile>(tiles.length);
            for (int i = 0; i < tiles.length; i++) {
                String component = Protocol.bounded(components[i], 512);
                var rect = tiles[i];
                if ((!dev.ioncher.bridge.ShortcutIcon.valid(component) && ComponentName.unflattenFromString(component) == null) || rect == null || rect.isEmpty() ||
                    rect.left < 0 || rect.top < 0 || rect.right > 16384 || rect.bottom > 16384)
                    throw new IllegalArgumentException("Invalid HOME tile");
                result.add(new HomeTile(component, new android.graphics.Rect(rect)));
            }
            homeTiles = java.util.List.copyOf(result);
        }
        @Override public void setAnimationSettings(long revision, int openingZoom, int closingZoom, int blur, int speed) {
            authenticateLauncher();
            updateAnimationSettings(revision, new AnimationSettings(openingZoom, closingZoom, blur, speed));
        }
        @Override public void showOverview() {
            authenticateLauncher(); main.post(() -> overviewAction.run());
        }
        @Override public boolean prepareLaunch(String component, android.os.UserHandle user,
                                               android.graphics.Rect icon, long uptime) {
            authenticateLauncher();
            HomeTransitionController controller = windows;
            if (controller == null || !controller.prepareLaunch(component, user, icon, uptime)) return false;
            ComponentName prepared = controller.preparedComponent(uptime);
            InteractiveRecents recents = interactive;
            if (prepared == null || (recents != null && !recents.prepareLaunch(prepared, icon, uptime))) {
                controller.cancelLaunch(uptime); return false;
            }
            wallpaperMirror.warm();
            return true;
        }
        @Override public android.os.Bundle prepareShortcutLaunch(String pkg, String key, android.os.UserHandle user,
                                                               android.graphics.Rect icon, long uptime) {
            authenticateLauncher();
            HomeTransitionController controller = windows;
            if (controller == null) return null;
            android.os.Bundle options = controller.prepareShortcut(pkg, key, user, icon, uptime);
            if (options == null) return null;
            InteractiveRecents recents = interactive;
            // A shortcut must run its action. Never reverse or join the package's main task.
            if (recents != null && !recents.finishForLaunch()) { controller.cancelLaunch(uptime); return null; }
            wallpaperMirror.warm();
            return options;
        }
        @Override public void setHomeTargets(String[] components, android.graphics.Rect[] icons) {
            authenticateLauncher();
            HomeTransitionController controller = windows;
            if (controller != null) controller.setHomeTargets(components, icons);
            wallpaperMirror.warm();
        }
        @Override public void setHomeIconArtwork(String component, android.graphics.Bitmap artwork) {
            authenticateLauncher();
            HomeTransitionController controller=windows;
            if (controller!=null) controller.setHomeIconArtwork(component,artwork);
        }
        @Override public void cancelLaunch(long uptime) {
            authenticateLauncher();
            if (uptime < 1) throw new IllegalArgumentException("Invalid launch time");
            HomeTransitionController controller = windows;
            if (controller != null) controller.cancelLaunch(uptime);
            InteractiveRecents recents = interactive;
            if (recents != null) recents.cancelLaunch(uptime);
        }
        @Override public boolean resumeReturningApp(String component, android.os.UserHandle user, long uptime,
                                                    dev.ioncher.bridge.ILaunchClaim claim) {
            authenticateLauncher();
            Protocol.bounded(component, 512);
            ComponentName app = ComponentName.unflattenFromString(component);
            long now = android.os.SystemClock.uptimeMillis();
            if (app == null || user == null || claim == null || uptime < 1 || uptime > now || now - uptime > 1000)
                throw new IllegalArgumentException("Invalid return reversal");
            if (!user.equals(android.os.Process.myUserHandle()) || !canRecents()) return false;
            InteractiveRecents recents = interactive;
            return recents != null && recents.resumeReturningApp(app, uptime, claim);
        }
        @Override public void setObservationEnabled(boolean value) {
            int uid = android.os.Binder.getCallingUid();
            try {
                int expected = context.getPackageManager().getPackageUid(Protocol.LAUNCHER_PACKAGE, 0);
                if (uid != expected) throw new SecurityException("Launcher UID required");
            } catch (PackageManager.NameNotFoundException e) {
                throw new SecurityException("Launcher missing", e);
            }
            enabled = value;
        }
    };
    BridgeClient(Context context, Handler main, Handler worker, String adapter) {
        this.context = context;
        this.main = main;
        this.worker = worker;
        this.adapter = adapter;
        this.wallpaperDepth = new WallpaperDepth(context, main, worker);
        this.wallpaperMirror = new WallpaperMirror(context, worker);
    }
    void start() {
        main.post(() -> {
            if (started) return;
            started = true;
            IntentFilter unlocked = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
            unlocked.addAction(Intent.ACTION_USER_PRESENT);
            context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent event) { attempts = 0; bind(); }
            }, unlocked, Context.RECEIVER_EXPORTED);
            IntentFilter packages = new IntentFilter();
            packages.addAction(Intent.ACTION_PACKAGE_ADDED);
            packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
            packages.addDataScheme("package");
            context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent event) {
                    if (event.getData() != null && Protocol.LAUNCHER_PACKAGE.equals(
                        event.getData().getSchemeSpecificPart())) { launcherUid = -1; attempts = 0; bind(); }
                }
            }, packages, Context.RECEIVER_EXPORTED);
            IntentFilter wallpaper = new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED);
            wallpaper.addAction("android.intent.action.USER_SWITCHED");
            wallpaper.addAction(Intent.ACTION_SCREEN_OFF);
            wallpaper.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            try {
                context.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ignored, Intent event) {
                        String action = event.getAction();
                        if (Intent.ACTION_WALLPAPER_CHANGED.equals(action) || Intent.ACTION_CONFIGURATION_CHANGED.equals(action))
                            wallpaperMirror.invalidate();
                        else wallpaperMirror.enabled(false);
                    }
                }, wallpaper, Context.RECEIVER_NOT_EXPORTED);
                wallpaperMirrorLifecycleReady = true;
            } catch (RuntimeException unavailable) { /* Keep the platform zoom path if invalidation cannot be installed. */ }
            bind();
        });
    }
    void bind() {
        main.post(() -> {
            if (bound) return;
            attempts++;
            try {
                // Companion APKs must use the same signing key; do not hand off to a squatter.
                if (context.getPackageManager().checkSignatures(
                    "dev.ioncher.hook", Protocol.LAUNCHER_PACKAGE) != PackageManager.SIGNATURE_MATCH) {
                    Log.w("IoncherHook", "Launcher absent or companion signature mismatch");
                    retry();
                    return;
                }
                launcherUid = context.getPackageManager().getPackageUid(Protocol.LAUNCHER_PACKAGE, 0);
                Intent intent = new Intent().setComponent(
                    new ComponentName(Protocol.LAUNCHER_PACKAGE, Protocol.SERVICE_CLASS));
                bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
                if (!bound) retry();
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                Log.w("IoncherHook", "Bridge unavailable; stock transitions retained", e);
                retry();
            }
        });
    }
    private void retry() { if (attempts < 12) main.postDelayed(this::bind, 5000); }
    void onClientDeath(Runnable listener) { onDeath = listener; }
    void inputSession(IQuickstepInput value) { input = value; }
    void authenticateLauncher() {
        int uid = android.os.Binder.getCallingUid();
        try {
            int expected = launcherUid;
            if (expected < 0) {
                if (context.getPackageManager().checkSignatures("dev.ioncher.hook", Protocol.LAUNCHER_PACKAGE) !=
                    PackageManager.SIGNATURE_MATCH) throw new SecurityException("Companion signature mismatch");
                expected = context.getPackageManager().getPackageUid(Protocol.LAUNCHER_PACKAGE, 0);
                launcherUid = expected;
            }
            if (uid != expected)
                throw new SecurityException("Launcher UID required");
        } catch (PackageManager.NameNotFoundException error) {
            throw new SecurityException("Launcher missing", error);
        }
    }
    boolean canAnimate() { return animationEnabled && animation != null && remote != null; }
    void overviewAction(Runnable action) { overviewAction = action; }
    void recentsAvailable(java.util.function.BooleanSupplier available) { recentsAvailable = available; }
    boolean canRecents() { return recentsEnabled && animation != null && remote != null; }
    boolean recentsClientReady() { return recentsClientReady && animation != null && remote != null; }
    boolean standaloneRequested() { return standaloneRequested; }
    IQuickstepControl quickstepControl() { return quickstepControl; }
    void standaloneActive(boolean active) { standaloneActive = active; }
    void publishProviderState(boolean active) {
        worker.post(() -> {
            IIoncherBridge bridge = remote;
            if (bridge == null) return;
            try {
                bridge.setInputProviderState(active && standaloneActive, android.os.SystemClock.uptimeMillis());
                int capabilities = bridge.getClientCapabilities();
                recentsEnabled = recentsAvailable.getAsBoolean() &&
                    (capabilities & Protocol.CAP_INTERACTIVE_RECENTS) != 0;
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void worker(Runnable action) { worker.post(action); }
    private synchronized Handler motionWorker() {
        if (motionWorker == null) {
            var thread = new android.os.HandlerThread("IoncherMotionIpc");
            thread.start(); motionWorker = new Handler(thread.getLooper());
        }
        return motionWorker;
    }
    synchronized void artwork(Runnable action) {
        if (artworkWorker == null) {
            var thread = new android.os.HandlerThread("IoncherArtwork");
            thread.start(); artworkWorker = new Handler(thread.getLooper());
        }
        artworkWorker.post(action);
    }
    void motion(Runnable action) { motionWorker().post(action); }
    synchronized void snapshot(Runnable action) {
        if (snapshotWorker == null) {
            var thread = new android.os.HandlerThread("IoncherSnapshots");
            thread.start(); snapshotWorker = new Handler(thread.getLooper());
        }
        snapshotWorker.post(action);
    }
    ActivityManager.RunningTaskInfo openingTask() {
        HomeTransitionController controller = windows;
        return controller != null && canAnimate() ? controller.openingTask() : null;
    }
    boolean canOverlapGesture(int taskId) {
        HomeTransitionController controller = windows;
        return controller != null && controller.canOverlapGesture(taskId);
    }
    void warmWallpaper() { wallpaperMirror.warm(); }
    void consumeLaunchTicket(long time) {
        HomeTransitionController controller = windows;
        if (controller != null) controller.cancelLaunch(time);
    }
    void beforeGesture(boolean preserve, java.util.function.Consumer<GestureHandoff> ready) {
        wallpaperMirror.warm();
        HomeTransitionController controller = windows;
        if (controller == null) ready.accept(new GestureHandoff()); else controller.finishForGesture(preserve, ready);
    }
    private void historyCall(RemoteHistory action) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null && remote != null) action.run(target);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    @FunctionalInterface private interface RemoteHistory { void run(ILauncherAnimation target) throws RemoteException; }
    void historyStarted(long id, long recentsId, android.os.Bundle[] tasks, dev.ioncher.bridge.IHistorySession session) {
        // Continuation, outgoing end, and later catalogue events keep Binder order.
        historyCall(target -> target.historyStarted(id, recentsId, tasks, session));
    }
    void historyProgress(long id, float progress, int destination) {
        historyCall(target -> target.historyProgress(id, progress, destination));
    }
    void historyTaskRemoved(long id, int task) { historyCall(target -> target.historyTaskRemoved(id, task)); }
    void historyEnded(long id) { historyCall(target -> target.historyEnded(id)); }
    void recentsStarted(long id, android.os.Bundle[] tasks, dev.ioncher.bridge.IRecentsSession session) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target == null) { onDeath.run(); return; }
                target.recentsStarted(id, tasks, session);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsCatalogue(long id, android.os.Bundle[] tasks, dev.ioncher.bridge.IHistorySession session) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.recentsCatalogue(id, tasks, session);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsTaskRemoved(long id, int task) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.recentsTaskRemoved(id, task);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsDepth(long id, float depth, boolean joinedWindows) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.recentsDepth(id, depth, joinedWindows);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsProgress(long id, float progress, int destination, float velocity, float horizontal) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.gestureProgress(id, progress, destination, velocity, horizontal);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsTakeover(long id, android.os.Bundle[] poses, float progress, int destination,
                         float velocity, float horizontal) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.recentsTakeover(id, poses, progress, destination, velocity, horizontal);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void recentsEnded(long id, boolean cancelled) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.recentsEnded(id, cancelled);
            } catch (RemoteException | RuntimeException error) { /* Shell already completed. */ }
        });
    }
    void homeTap(long id, String component, float x, float y, long time) {
        historyCall(target -> target.homeTap(id, component, x, y, time));
    }
    void overviewInput(long id, int action, float x, float y, long downTime, long time) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.overviewInput(id, action, x, y, downTime, time);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    boolean animate(long id, android.view.SurfaceControl leash, android.graphics.Rect bounds,
                    android.graphics.Rect icon, String app, int taskId, boolean opening,
                    ITransitionFinish completion, double[] initialMotion, java.util.function.BooleanSupplier alive) {
        ILauncherAnimation target = animation;
        if (!canAnimate() || target == null) return false;
        // Parcel in the worker. SystemUI bounds compatible merged HOME transitions to eight.
        return motionWorker().post(() -> {
            try { if (alive.getAsBoolean()) target.animateWindow(id, leash, bounds, icon, app, taskId, opening, completion, initialMotion); }
            catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void cancel(long id) {
        ILauncherAnimation target = animation;
        if (target != null) motion(() -> {
            try { target.cancel(id); } catch (RemoteException | RuntimeException ignored) { /* Watchdog owns finish. */ }
        });
    }
    void retargetWindow(long id, boolean opening) {
        ILauncherAnimation target = animation;
        if (target != null) motion(() -> {
            try { target.retargetWindow(id, opening); }
            catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void homeIconState(long id, boolean recents, String[] packages, dev.ioncher.bridge.IHomeIconsReady ready) {
        ILauncherAnimation target = animation;
        if (target == null) return;
        motion(() -> {
            try { target.homeIconState(id, recents, packages, ready); }
            catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    void windowMotionState(long id, boolean active) {
        motion(() -> {
            try {
                ILauncherAnimation target = animation;
                if (target != null) target.windowMotionState(id, active);
            } catch (RemoteException | RuntimeException error) { onDeath.run(); }
        });
    }
    private void pollCapabilities(IIoncherBridge bridge) {
        if (remote != bridge) return;
        try {
            // Publish actual channel ownership, not a preference; expires at the launcher if
            // either process/worker stops. All synchronous Binder calls stay on this worker.
            bridge.setInputProviderState(standaloneActive, android.os.SystemClock.uptimeMillis());
            quickstepControl = bridge.getQuickstepControl();
            int capabilities = bridge.getClientCapabilities();
            standaloneRequested = (capabilities & Protocol.CAP_STANDALONE_REQUEST) != 0;
            recentsClientReady = recentsAvailable.getAsBoolean() &&
                (capabilities & Protocol.CAP_RECENTS_CLIENT) != 0;
            animationEnabled = (capabilities & Protocol.CAP_OWN_TRANSITION) != 0;
            recentsEnabled = recentsAvailable.getAsBoolean() &&
                (capabilities & Protocol.CAP_INTERACTIVE_RECENTS) != 0;
            updateWallpaperAvailability(bridge);
            InteractiveRecents controller = interactive;
            if (controller != null) controller.checkOverviewForeground();
            if (lastCapabilities != capabilities || lastRecents != recentsEnabled) {
                Log.i("IoncherHook", "Client capabilities=" + capabilities +
                    ", interactive adapter ready=" + recentsAvailable.getAsBoolean());
                lastCapabilities = capabilities; lastRecents = recentsEnabled;
            }
        } catch (RemoteException | RuntimeException error) { disconnect(); return; }
        worker.postDelayed(() -> pollCapabilities(bridge), 500);
    }
    private void updateWallpaperAvailability(IIoncherBridge bridge) {
        boolean eligible = false;
        try {
            HomeTransitionController controller = windows;
            if ((recentsEnabled || (animationEnabled && controller != null && controller.supportsWallpaperMotion())) &&
                ValueAnimator.areAnimatorsEnabled()) {
                var home = context.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
                var keyguard = context.getSystemService(KeyguardManager.class);
                eligible = home != null && Protocol.LAUNCHER_PACKAGE.equals(home.activityInfo.packageName) &&
                    keyguard != null && !keyguard.isKeyguardLocked();
            }
        } catch (RuntimeException ignored) { /* Wallpaper eligibility is cosmetic, not connection health. */ }
        boolean enabled = eligible && remote == bridge;
        wallpaperDepth.enabled(enabled);
        wallpaperMirror.enabled(enabled && wallpaperMirrorLifecycleReady);
        if (enabled && wallpaperMirrorLifecycleReady) wallpaperMirror.warm();
    }
    private int lastCapabilities = -1;
    private boolean lastRecents;
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        worker.post(() -> {
            try {
                IIoncherBridge bridge = IIoncherBridge.Stub.asInterface(binder);
                if (bridge.getProtocolVersion() != Protocol.VERSION) {
                    Log.w("IoncherHook", "Bridge protocol mismatch; reconnect after companion update");
                    disconnect(); return;
                }
                IBinder.DeathRecipient recipient = () -> {
                    if (remote != null && remote.asBinder() == binder) disconnect();
                };
                binder.linkToDeath(recipient, 0);
                ILauncherAnimation animationClient;
                try {
                    bridge.attach(session, Protocol.VERSION, Protocol.CAP_OBSERVE |
                        Protocol.CAP_INTERACTIVE_RECENTS,
                        adapter, Build.FINGERPRINT);
                    if (input != null) bridge.attachInput(input);
                    animationClient = bridge.getAnimationClient();
                    long[] values = bridge.getAnimationSettings();
                    if (values == null || values.length != 5) throw new IllegalArgumentException("Invalid animation profile");
                    updateAnimationSettings(values[0], new AnimationSettings(Math.toIntExact(values[1]),
                        Math.toIntExact(values[2]), Math.toIntExact(values[3]), Math.toIntExact(values[4])));
                } catch (RemoteException | RuntimeException e) {
                    binder.unlinkToDeath(recipient, 0);
                    throw e;
                }
                if (!binder.isBinderAlive()) {
                    binder.unlinkToDeath(recipient, 0);
                    return;
                }
                death = recipient;
                animation = animationClient;
                remote = bridge;
                attempts = 0;
                pollCapabilities(bridge);
                Log.i("IoncherHook", "Authenticated observation bridge connected");
            } catch (RemoteException | RuntimeException e) {
                Log.w("IoncherHook", "Protocol negotiation failed; stock transitions retained", e);
                disconnect();
            }
        });
    }
    void observed(int type, int changes) {
        if (!enabled || remote == null || changes < 0 || changes > 512 ||
            !pending.compareAndSet(false, true)) return;
        worker.post(() -> {
            try {
                IIoncherBridge target = remote;
                if (target != null) target.transitionObserved(sequence.incrementAndGet(), type, changes);
            } catch (RemoteException | RuntimeException e) {
                disconnect();
            } finally { pending.set(false); }
        });
    }
    private void disconnect() {
        IIoncherBridge old = remote;
        remote = null;
        launcherUid = -1;
        animationEnabled = false;
        recentsEnabled = false;
        recentsClientReady = false;
        standaloneRequested = false;
        standaloneActive = false;
        quickstepControl = null;
        animation = null;
        if (old != null && death != null) old.asBinder().unlinkToDeath(death, 0);
        death = null;
        wallpaperDepth.enabled(false);
        wallpaperMirror.enabled(false);
        onDeath.run();
        HomeTransitionController controller = windows;
        if (controller != null) controller.clearTargets();
        // A failed capability poll need not kill the Android binding. Leaving it bound
        // makes bind() a permanent no-op after the next unlock.
        main.post(() -> {
            if (remote != null) return;
            if (bound) { context.unbindService(this); bound = false; }
            retry();
        });
    }
    @Override public void onServiceDisconnected(ComponentName name) { disconnect(); }
    @Override public void onNullBinding(ComponentName name) {
        disconnect();
    }
    @Override public void onBindingDied(ComponentName name) {
        disconnect();
    }
}
