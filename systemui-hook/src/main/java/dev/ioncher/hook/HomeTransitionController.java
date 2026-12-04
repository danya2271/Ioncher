package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.animation.ValueAnimator;
import android.util.Log;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.TransitionLease;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/** Selected-HOME fullscreen transitions only. Unknown contracts remain with WMShell. */
final class HomeTransitionController {
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final ConcurrentHashMap<IBinder, Owned> active = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private volatile boolean lifecycleHooksReady;
    private Map<String, Rect> targets = Map.of();
    private final Map<String, Rect> launchedTargets = new java.util.LinkedHashMap<>();
    private Ticket ticket;
    private record Ticket(ComponentName component, int userId, Rect icon, long time) {}
    private record Wallpaper(SurfaceControl leash, Point offset, int layer) {}
    private record Candidate(SurfaceControl leash, SurfaceControl home, SurfaceControl root, Rect bounds,
                             Point offset, String app, Rect icon, boolean opening,
                             List<Wallpaper> wallpapers, Rect homeBounds) {}

    HomeTransitionController(Context context, Handler main, BridgeClient client) {
        this.context = context; this.main = main; this.client = client;
    }
    void ready() { lifecycleHooksReady = true; }
    private boolean selectedHome() {
        var home = context.getPackageManager().resolveActivity(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        return home != null && Protocol.LAUNCHER_PACKAGE.equals(home.activityInfo.packageName);
    }
    private static void validateIcon(Rect icon) {
        if (icon == null || icon.width() < 1 || icon.height() < 1 || icon.width() > 2048 ||
            icon.height() > 2048 || icon.left < 0 || icon.top < 0 || icon.right > 16384 || icon.bottom > 16384)
            throw new IllegalArgumentException("Invalid icon bounds");
    }
    synchronized boolean prepareLaunch(String component, android.os.UserHandle user, Rect icon, long time) {
        Protocol.bounded(component, 512);
        ComponentName name = ComponentName.unflattenFromString(component);
        validateIcon(icon);
        long now = SystemClock.uptimeMillis();
        if (name == null || user == null || time < 1 || time > now || now - time > 1000)
            throw new IllegalArgumentException("Invalid launch ticket");
        // This adapter deliberately excludes cross-user task transitions.
        if (!lifecycleHooksReady || !client.canAnimate() || !selectedHome() ||
            !user.equals(android.os.Process.myUserHandle())) return false;
        try {
            // Resolve launcher aliases before matching task identities.
            android.content.pm.ActivityInfo activity = context.getPackageManager().getActivityInfo(name, 0);
            if (activity.targetActivity != null)
                name = new ComponentName(activity.packageName, activity.targetActivity);
            int userId = (Integer) android.os.UserHandle.class.getMethod("getIdentifier").invoke(user);
            ticket = new Ticket(name, userId, new Rect(icon), time);
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return false;
        }
        return true;
    }
    synchronized void setHomeTargets(String[] components, Rect[] icons) {
        if (components == null || icons == null || components.length != icons.length || components.length > 128)
            throw new IllegalArgumentException("Invalid HOME targets");
        Map<String, Rect> next = new HashMap<>();
        for (int i = 0; i < components.length; i++) {
            ComponentName name = ComponentName.unflattenFromString(Protocol.bounded(components[i], 512));
            if (name == null) throw new IllegalArgumentException("Invalid component");
            validateIcon(icons[i]);
            next.put(name.getPackageName(), new Rect(icons[i]));
        }
        for (var entry : next.entrySet())
            if (!entry.getValue().equals(launchedTargets.get(entry.getKey())))
                launchedTargets.remove(entry.getKey());
        targets = Map.copyOf(next);
        launchedTargets.keySet().retainAll(next.keySet());
    }
    synchronized void clearTargets() { ticket = null; targets = Map.of(); launchedTargets.clear(); }
    synchronized Rect iconTarget(String app) {
        Rect icon = launchedTargets.getOrDefault(app, targets.get(app));
        return icon == null ? null : new Rect(icon);
    }
    synchronized void cancelLaunch(long time) {
        if (ticket != null && ticket.time() == time) ticket = null;
    }
    private final class Owned {
        final IBinder token;
        final long id;
        final Candidate candidate;
        final SurfaceControl wrapper;
        final Method remove, corners, blur;
        final Object callback;
        final Method finish;
        final SurfaceControl.Transaction finishTransaction;
        final TransitionLease lease;
        final Runnable timeout;
        final Executor shell;
        final Executor frameExecutor;
        private record Backdrop(SurfaceControl leash, SurfaceControl wrapper, Point offset) {}
        final java.util.ArrayList<Backdrop> backdrops = new java.util.ArrayList<>();
        SurfaceControl blurLayer;
        SurfaceControl homeWrapper;
        TransitionIcon icon;
        volatile boolean consumed;
        boolean restored;
        private record Frame(RectF bounds, float alpha, float depth, float radius, IFrameCommit committed) {}
        private Frame pendingFrame;
        private boolean frameQueued;
        Owned(IBinder token, long id, Candidate candidate, SurfaceControl wrapper,
              Method remove, Object callback, Method finish, SurfaceControl.Transaction finishTx,
              Executor shell, Executor frameExecutor) throws ReflectiveOperationException {
            this.token = token; this.id = id; this.candidate = candidate; this.wrapper = wrapper;
            this.remove = remove; this.callback = callback; this.finish = finish;
            this.finishTransaction = finishTx; this.shell = shell; this.frameExecutor = frameExecutor;
            corners = SurfaceControl.Transaction.class.getMethod("setCornerRadius", SurfaceControl.class, float.class);
            blur = SurfaceControl.Transaction.class.getMethod("setBackgroundBlurRadius", SurfaceControl.class, int.class);
            lease = new TransitionLease(shell, this::complete);
            timeout = () -> lease.finish(TransitionLease.Reason.TIMEOUT);
        }
        synchronized void frame(RectF bounds, float alpha, float depth, float radius, IFrameCommit committed) {
            if (lease.isDone()) return;
            if (pendingFrame != null && pendingFrame.committed() != null) return;
            pendingFrame = new Frame(new RectF(bounds), alpha, depth, radius, committed);
            if (frameQueued) return;
            frameQueued = true;
            frameExecutor.execute(() -> {
                Frame frame;
                synchronized (this) { frameQueued = false; frame = pendingFrame; pendingFrame = null; }
                if (lease.isDone()) return;
                float d = frame.depth();
                client.depth(backdrops.isEmpty() ? d : 0f);
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    if (wrapper.isValid()) SurfaceFrames.apply(tx, wrapper, candidate.bounds(),
                        frame.bounds(), frame.alpha(), frame.radius(), 0, 0, corners);
                    if (icon != null) icon.frame(tx, frame.bounds(), 1f - frame.alpha(), 0, 0);
                    if (homeWrapper != null && homeWrapper.isValid()) {
                        Rect home = candidate.homeBounds();
                        float scale = 1f - .075f * d;
                        tx.setScale(homeWrapper, scale, scale)
                            .setPosition(homeWrapper, home.left + home.width() * (1f - scale) / 2,
                                home.top + home.height() * (1f - scale) / 2)
                            .setAlpha(homeWrapper, 1f - .18f * d);
                    }
                    // Animate disposable parents, leaving original wallpaper geometry untouched.
                    for (Backdrop backdrop : backdrops) if (backdrop.wrapper().isValid()) {
                        float scale = 1f + .045f * d;
                        tx.setScale(backdrop.wrapper(), scale, scale)
                            .setPosition(backdrop.wrapper(),
                                backdrop.offset().x - candidate.bounds().width() * .0225f * d,
                                backdrop.offset().y - candidate.bounds().height() * .0225f * d);
                    }
                    if (blurLayer != null && blurLayer.isValid())
                        blur.invoke(tx, blurLayer, Math.round(24 * context.getResources().getDisplayMetrics().density * d));
                    if (frame.committed() != null) tx.addTransactionCommittedListener(frameExecutor, () -> {
                        if (lease.isDone()) return;
                        try { frame.committed().committed(id); }
                        catch (android.os.RemoteException error) { lease.finish(TransitionLease.Reason.CLIENT_DIED); }
                    });
                    tx.apply();
                } catch (ReflectiveOperationException | RuntimeException error) {
                    lease.finish(TransitionLease.Reason.CANCELLED);
                }
            });
        }
        void reset(SurfaceControl.Transaction tx) throws ReflectiveOperationException {
            if (candidate.leash().isValid() && candidate.root().isValid())
                tx.reparent(candidate.leash(), candidate.root())
                    .setPosition(candidate.leash(), candidate.offset().x, candidate.offset().y);
            if (wrapper.isValid()) remove.invoke(tx, wrapper);
            if (homeWrapper != null) {
                if (candidate.home().isValid() && candidate.root().isValid())
                    tx.reparent(candidate.home(), candidate.root()).setPosition(candidate.home(),
                        candidate.homeBounds().left, candidate.homeBounds().top);
                if (homeWrapper.isValid()) remove.invoke(tx, homeWrapper);
            }
            if (icon != null) icon.remove(tx);
            for (Backdrop backdrop : backdrops) {
                if (backdrop.leash().isValid() && candidate.root().isValid())
                    tx.reparent(backdrop.leash(), candidate.root())
                        .setPosition(backdrop.leash(), backdrop.offset().x, backdrop.offset().y);
                if (backdrop.wrapper().isValid()) remove.invoke(tx, backdrop.wrapper());
            }
            if (blurLayer != null && blurLayer.isValid()) remove.invoke(tx, blurLayer);
        }
        void restoreInto(SurfaceControl.Transaction target) throws ReflectiveOperationException {
            if (restored) return;
            try (SurfaceControl.Transaction cleanup = new SurfaceControl.Transaction()) {
                reset(cleanup);
                if (target == null) cleanup.apply();
                else {
                    // Merge consumes operations, without applying/closing Shell's transaction.
                    // Preserve Android's final parent/position after our temporary reset.
                    cleanup.merge(target);
                    target.merge(cleanup);
                }
            }
            restored = true;
        }
        void complete(TransitionLease.Reason reason) {
            active.remove(token, this);
            main.removeCallbacks(timeout);
            client.cancel(id);
            client.depth(0f);
            try {
                if (!restored) restoreInto(consumed ? null : finishTransaction);
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Surface restore failed; finishing transition", error);
            } finally {
                Log.i("IoncherHook", "Window transition completed; opening=" + candidate.opening() +
                    ", reason=" + reason);
                if (!consumed) {
                    try { finish.invoke(callback, new Object[finish.getParameterCount()]); }
                    catch (ReflectiveOperationException error) { Log.e("IoncherHook", "Shell completion failed", error); }
                }
                wrapper.release();
                for (Backdrop backdrop : backdrops) backdrop.wrapper().release();
                if (blurLayer != null) blurLayer.release();
                if (homeWrapper != null) homeWrapper.release();
                if (icon != null) icon.layer.release();
            }
        }
    }
    boolean tryStart(Object handler, Object[] args) {
        if (!lifecycleHooksReady || !active.isEmpty() || !client.canAnimate() ||
            !ValueAnimator.areAnimatorsEnabled()) return false;
        Owned owned = null;
        SurfaceControl wrapper = null;
        boolean claimed = false;
        try {
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked() || !selectedHome()) return false;
            Candidate candidate = candidate(args[1]);
            if (candidate == null || active.containsKey((IBinder) args[0])) return false;
            Executor shell = (Executor) field(handler, "mMainExecutor");
            Class<?> finishType = Class.forName(
                "com.android.wm.shell.transition.Transitions$TransitionFinishCallback", false,
                handler.getClass().getClassLoader());
            Method finish = java.util.Arrays.stream(finishType.getMethods())
                .filter(m -> m.getName().equals("onTransitionFinished") &&
                    (m.getParameterCount() == 1 || m.getParameterCount() == 2) &&
                    java.util.Arrays.stream(m.getParameterTypes()).noneMatch(Class::isPrimitive))
                .findFirst().orElseThrow();
            Object callback = args[args.length - 1];
            if (!finishType.isInstance(callback)) return false;
            SurfaceControl.Transaction start = (SurfaceControl.Transaction) args[args.length - 3];
            SurfaceControl.Transaction finishTx = (SurfaceControl.Transaction) args[args.length - 2];
            Method remove = SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class);
            Class<?> builderType = Class.forName("android.view.SurfaceControl$Builder");
            Object builder = builderType.getConstructor().newInstance();
            builderType.getMethod("setName", String.class).invoke(builder, "Ioncher window animation");
            builderType.getMethod("setParent", SurfaceControl.class).invoke(builder, candidate.root());
            builderType.getMethod("setContainerLayer").invoke(builder);
            wrapper = (SurfaceControl) builderType.getMethod("build").invoke(builder);
            // Always enqueue completion, even if called on Shell's main looper during admission.
            Executor deferredShell = command -> {
                // Delay only inline callbacks during admission. Never route frame/commit work
                // through SystemUI's ViewRoot looper.
                client.worker(() -> shell.execute(command));
            };
            owned = new Owned((IBinder) args[0], ids.incrementAndGet(), candidate, wrapper,
                remove, callback, finish, finishTx, deferredShell, shell);
            Owned session = owned;
            ITransitionFinish completion = new ITransitionFinish.Stub() {
                @Override public void frame(long id, RectF bounds, float alpha, float depth,
                                            float radius, IFrameCommit committed) {
                    client.authenticateLauncher();
                    SurfaceFrames.validate(bounds, alpha, depth, radius);
                    if (id == session.id) session.frame(bounds, alpha, depth, radius, committed);
                }
                @Override public void finish(long id) {
                    client.authenticateLauncher();
                    if (id == session.id) session.lease.finish(TransitionLease.Reason.FINISHED);
                }
            };
            if (active.putIfAbsent(owned.token, owned) != null) { discard(wrapper, remove); return false; }
            if (!main.postDelayed(owned.timeout, 900)) {
                active.remove(owned.token, owned); discard(wrapper, remove); return false;
            }
            claimed = true;
            try { owned.icon = TransitionIcon.create(context, candidate.app(), candidate.root()); }
            catch (Exception unavailable) { Log.w("IoncherHook", "Icon artwork unavailable", unavailable); }
            owned.homeWrapper = buildLayer(candidate.root(), "Ioncher home motion", false);
            start.reparent(candidate.leash(), wrapper).setPosition(candidate.leash(), 0, 0)
                .setAlpha(candidate.leash(), 1f).setVisibility(candidate.leash(), true)
                .setAlpha(candidate.home(), 1f).setVisibility(candidate.home(), true)
                .setScale(candidate.leash(), 1f, 1f)
                .setPosition(wrapper, candidate.bounds().left, candidate.bounds().top)
                .setLayer(wrapper, 100).setVisibility(wrapper, true);
            if (owned.icon != null) {
                start.setLayer(owned.icon.layer, 101);
                owned.icon.frame(start, new RectF(candidate.icon()), candidate.opening() ? 1f : 0f, 0, 0);
            }
            Rect homeBounds = candidate.homeBounds();
            float homeScale = candidate.opening() ? 1f : .925f;
            start.reparent(candidate.home(), owned.homeWrapper).setPosition(candidate.home(), 0, 0)
                .setLayer(owned.homeWrapper, 50).setVisibility(owned.homeWrapper, true)
                .setScale(owned.homeWrapper, homeScale, homeScale)
                .setPosition(owned.homeWrapper, homeBounds.left + homeBounds.width() * (1f - homeScale) / 2,
                    homeBounds.top + homeBounds.height() * (1f - homeScale) / 2);
            for (Wallpaper wallpaper : candidate.wallpapers()) {
                SurfaceControl backdrop = buildLayer(candidate.root(), "Ioncher wallpaper motion", false);
                owned.backdrops.add(new Owned.Backdrop(wallpaper.leash(), backdrop, wallpaper.offset()));
                start.reparent(wallpaper.leash(), backdrop).setPosition(wallpaper.leash(), 0, 0)
                    .setPosition(backdrop, wallpaper.offset().x, wallpaper.offset().y)
                    .setLayer(backdrop, wallpaper.layer()).setVisibility(backdrop, true);
            }
            // The wallpaper commonly stays outside TransitionInfo. Blur must still cover
            // HOME and the real wallpaper below it, while leaving the app/icon above sharp.
            owned.blurLayer = buildLayer(candidate.root(), "Ioncher backdrop blur", true);
            start.setLayer(owned.blurLayer, 60).setCrop(owned.blurLayer, homeBounds)
                .setAlpha(owned.blurLayer, 1f).setVisibility(owned.blurLayer, true);
            owned.blur.invoke(start, owned.blurLayer, candidate.opening() ? 0 :
                Math.round(24 * context.getResources().getDisplayMetrics().density));
            client.depth(owned.backdrops.isEmpty() && !candidate.opening() ? 1f : 0f);
            if (candidate.opening()) {
                Rect bounds = candidate.bounds(), icon = candidate.icon();
                float scale = Math.max((float) icon.width() / bounds.width(), (float) icon.height() / bounds.height());
                int w = Math.round(icon.width() / scale), h = Math.round(icon.height() / scale);
                int x = (bounds.width() - w) / 2, y = (bounds.height() - h) / 2;
                start.setScale(wrapper, scale, scale)
                    .setCrop(wrapper, new Rect(x, y, x + w, y + h))
                    .setPosition(wrapper, icon.left - x * scale, icon.top - y * scale);
                owned.corners.invoke(start, wrapper, Math.min(w, h) * .22f);
            }
            start.apply();
            if (candidate.opening()) synchronized (this) {
                launchedTargets.put(candidate.app(), new Rect(candidate.icon()));
                while (launchedTargets.size() > 128)
                    launchedTargets.remove(launchedTargets.keySet().iterator().next());
            }
            if (!client.animate(owned.id, wrapper, candidate.bounds(), candidate.icon(), candidate.app(),
                candidate.opening(), completion, () -> !session.lease.isDone()))
                owned.lease.finish(TransitionLease.Reason.CLIENT_DIED);
            Log.i("IoncherHook", "Window transition owned; opening=" + candidate.opening());
            return true;
        } catch (Throwable error) {
            Log.w("IoncherHook", "Window adapter unavailable; stock retained unless already claimed", error);
            if (claimed && owned != null) { owned.lease.finish(TransitionLease.Reason.CANCELLED); return true; }
            if (wrapper != null) {
                try { discard(wrapper, SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class)); }
                catch (ReflectiveOperationException cleanup) { wrapper.release(); }
            }
            return false;
        }
    }
    void clientDied() { for (Owned s : active.values()) s.lease.finish(TransitionLease.Reason.CLIENT_DIED); }
    void merged(IBinder target) { Owned s = active.get(target); if (s != null) s.lease.finish(TransitionLease.Reason.CANCELLED); }
    void consumed(IBinder token, SurfaceControl.Transaction finish) {
        Owned s = active.get(token);
        if (s != null) {
            s.consumed = true;
            // Called on Shell's executor before the original callback can release info surfaces.
            try { s.restoreInto(finish); }
            catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Consumed transition restore failed", error);
            }
            s.lease.finish(TransitionLease.Reason.CONSUMED);
        }
    }
    private synchronized Candidate candidate(Object info) throws Exception {
        if (info == null) return null;
        int type = (Integer) call(info, "getType");
        if (type < 1 || type > 4 || (Integer) call(info, "getFlags") != 0 ||
            (Integer) call(info, "getRootCount") != 1) return null;
        List<?> changes = (List<?>) call(info, "getChanges");
        if (changes.size() < 2 || changes.size() > 64) return null;
        Object root = info.getClass().getMethod("getRoot", int.class).invoke(info, 0);
        if ((Integer) call(root, "getDisplayId") != 0) return null;
        Point rootOffset = (Point) call(root, "getOffset");
        if (rootOffset.x != 0 || rootOffset.y != 0) return null;
        Object home = null, app = null;
        List<Wallpaper> wallpapers = new java.util.ArrayList<>();
        Method independent = info.getClass().getMethod("isIndependent", changes.get(0).getClass(), info.getClass());
        for (Object change : changes) {
            int flags = (Integer) call(change, "getFlags");
            if (!call(change, "getStartRotation").equals(call(change, "getEndRotation"))) return null;
            if ((flags & 2) != 0) {
                if (call(change, "getTaskInfo") != null || call(change, "getParent") != null) return null;
                SurfaceControl wallpaper = (SurfaceControl) call(change, "getLeash");
                Rect bounds = (Rect) call(change, "getStartAbsBounds");
                int mode = (Integer) call(change, "getMode");
                int index = changes.indexOf(change);
                int layer = (mode == 1 || mode == 3) ? -1 - index : -changes.size() - 1 - index;
                if (wallpaper.isValid()) wallpapers.add(new Wallpaper(wallpaper,
                    new Point(bounds.left, bounds.top), layer));
                continue;
            }
            if (!(Boolean) independent.invoke(null, change, info)) continue;
            if (call(change, "getParent") != null) return null;
            if ((flags & ~(1 | (1 << 10) | (1 << 20))) != 0) return null;
            ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
            if (task == null || task.baseActivity == null) return null;
            Object window = field(field(task, "configuration"), "windowConfiguration");
            if ((Integer) call(window, "getWindowingMode") != 1) return null;
            int activityType = (Integer) call(window, "getActivityType");
            if (activityType == 2 && Protocol.LAUNCHER_PACKAGE.equals(task.baseActivity.getPackageName())) {
                if (home != null) return null;
                home = change;
            } else if (activityType == 1) {
                if (app != null) return null;
                app = change;
            } else return null;
        }
        if (home == null || app == null) return null;
        int appMode = (Integer) call(app, "getMode"), homeMode = (Integer) call(home, "getMode");
        boolean opening = appMode == 1 || appMode == 3;
        if (opening ? homeMode != 2 && homeMode != 4 :
            (appMode != 2 && appMode != 4) || (homeMode != 1 && homeMode != 3)) return null;
        Rect bounds = new Rect((Rect) call(app, opening ? "getEndAbsBounds" : "getStartAbsBounds"));
        if (bounds.width() < 1 || bounds.height() < 1 || bounds.width() > 16384 || bounds.height() > 16384) return null;
        ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(app, "getTaskInfo");
        int owner = (Integer) android.os.UserHandle.class.getMethod("getIdentifier")
            .invoke(android.os.Process.myUserHandle());
        if ((Integer) field(task, "userId") != owner) return null;
        ComponentName component = task.topActivity != null ? task.topActivity : task.baseActivity;
        Rect icon;
        if (opening) {
            Ticket pending = ticket;
            if (pending == null || SystemClock.uptimeMillis() - pending.time() > 1500 ||
                // A reused task can report its root activity while the new activity is being
                // collected. The authenticated, one-use ticket still binds package and user.
                !pending.component().getPackageName().equals(component.getPackageName()) ||
                pending.userId() != (Integer) field(task, "userId")) return null;
            icon = pending.icon();
            ticket = null;
        } else icon = launchedTargets.getOrDefault(component.getPackageName(),
            targets.get(component.getPackageName()));
        Rect display = context.getSystemService(android.view.WindowManager.class)
            .getMaximumWindowMetrics().getBounds();
        if (icon == null || !display.contains(icon)) return null;
        SurfaceControl leash = (SurfaceControl) call(app, "getLeash");
        SurfaceControl rootLeash = (SurfaceControl) call(root, "getLeash");
        if (!leash.isValid() || !rootLeash.isValid()) return null;
        return new Candidate(leash, (SurfaceControl) call(home, "getLeash"), rootLeash,
            bounds, new Point(bounds.left, bounds.top),
            component.getPackageName(), new Rect(icon), opening, List.copyOf(wallpapers),
            new Rect((Rect) call(home, opening ? "getStartAbsBounds" : "getEndAbsBounds")));
    }
    private static SurfaceControl buildLayer(SurfaceControl parent, String name, boolean effect)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName("android.view.SurfaceControl$Builder");
        Object builder = type.getConstructor().newInstance();
        type.getMethod("setName", String.class).invoke(builder, name);
        type.getMethod("setParent", SurfaceControl.class).invoke(builder, parent);
        type.getMethod(effect ? "setEffectLayer" : "setContainerLayer").invoke(builder);
        return (SurfaceControl) type.getMethod("build").invoke(builder);
    }
    private static void discard(SurfaceControl wrapper, Method remove) {
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            if (wrapper.isValid()) { remove.invoke(tx, wrapper); tx.apply(); }
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w("IoncherHook", "Unused animation layer cleanup failed", error);
        } finally { wrapper.release(); }
    }
    private static Object call(Object object, String method) throws Exception {
        return object.getClass().getMethod(method).invoke(object);
    }
    private static Object field(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
            catch (NoSuchFieldException absent) { /* Try parent. */ }
        }
        throw new NoSuchFieldException(name);
    }
}
