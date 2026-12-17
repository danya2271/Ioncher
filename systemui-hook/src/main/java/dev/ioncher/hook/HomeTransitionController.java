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
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.TransitionLease;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.ShortcutIcon;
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
    private volatile boolean mergeLifecycleReady;
    private final java.util.LinkedHashMap<String, android.graphics.Bitmap> artworks=new java.util.LinkedHashMap<>();
    private Map<String, Rect> targets = Map.of();
    private final Map<String, Rect> launchedTargets = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<Long, Ticket> tickets = new java.util.LinkedHashMap<>();
    private record Ticket(ComponentName component, int userId, Rect icon, long time) {}
    private final ShortcutOrigins shortcuts = new ShortcutOrigins();
    private OverviewLaunch overviewLaunch;
    private final class OverviewLaunch {
        final int task, user;
        final String app;
        final Rect card;
        final float radius;
        final long expires = SystemClock.uptimeMillis() + 1500;
        final Runnable completed;
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        final Runnable timeout = this::finish;
        OverviewLaunch(int task, int user, String app, Rect card, float radius, Runnable completed) {
            this.task = task; this.user = user; this.app = app; this.card = new Rect(card);
            this.radius = radius; this.completed = completed;
        }
        boolean claim() {
            synchronized (HomeTransitionController.this) {
                if (overviewLaunch != this || done.get() || SystemClock.uptimeMillis() >= expires) return false;
                overviewLaunch = null;
                main.removeCallbacks(timeout);
                return true;
            }
        }
        boolean matches(ActivityManager.RunningTaskInfo info) throws ReflectiveOperationException {
            return !done.get() && SystemClock.uptimeMillis() < expires && info.taskId == task &&
                (Integer) PrivateAccess.get(info, "userId") == user && info.baseActivity != null &&
                app.equals(info.baseActivity.getPackageName());
        }
        // Acknowledging Shell submits its final transaction. Retain the launcher buffer
        // until that transaction actually hides HOME, without delaying Shell's callback.
        boolean finishAfterCommit(SurfaceControl.Transaction transaction, Executor executor) {
            if (transaction == null || !main.postDelayed(timeout, 160)) return false;
            try {
                transaction.addTransactionCommittedListener(executor, this::finish);
                return true;
            } catch (RuntimeException unavailable) {
                main.removeCallbacks(timeout);
                return false;
            }
        }
        void finish() {
            if (!done.compareAndSet(false, true)) return;
            main.removeCallbacks(timeout);
            synchronized (HomeTransitionController.this) {
                if (overviewLaunch == this) overviewLaunch = null;
            }
            main.post(completed);
        }
    }
    synchronized boolean prepareOverview(int task, String app, Rect card, float radius, Runnable completed) {
        validateOverview(card, radius);
        if (task < 0 || app == null || app.isEmpty() || app.length() > 256 || completed == null) throw new IllegalArgumentException("Invalid overview task");
        Rect display = context.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        if (!lifecycleHooksReady || !client.canAnimate() || !selectedHome() || !active.isEmpty() ||
            overviewLaunch != null || !ValueAnimator.areAnimatorsEnabled() ||
            display.width() >= display.height() || !Rect.intersects(display, card) ||
            card.width() > display.width() * 2 || card.height() > display.height() * 2) return false;
        OverviewLaunch request = new OverviewLaunch(task, 0, app, card, radius, completed);
        if (!main.postDelayed(request.timeout, 1500)) return false;
        overviewLaunch = request;
        return true;
    }
    static void validateOverview(Rect card, float radius) {
        if (card == null || card.isEmpty() || card.left < -16384 || card.top < -16384 ||
            card.right > 16384 || card.bottom > 16384 || card.width() > 16384 || card.height() > 16384 ||
            !Float.isFinite(radius) || radius < 0 || radius > 4096 ||
            radius > Math.min(card.width(), card.height()) / 2f)
            throw new IllegalArgumentException("Invalid overview geometry");
    }
    synchronized void cancelOverview() {
        if (overviewLaunch != null) overviewLaunch.finish();
    }
    synchronized void cancelOverview(Runnable owner) {
        if (overviewLaunch != null && overviewLaunch.completed == owner) overviewLaunch.finish();
    }
    private record Wallpaper(SurfaceControl leash, Point offset, int layer) {}
    private record Candidate(SurfaceControl leash, SurfaceControl home, SurfaceControl root, Rect bounds,
                             Point offset, String app, ActivityManager.RunningTaskInfo task, Rect icon, boolean opening,
                             List<Wallpaper> wallpapers, Rect homeBounds, OverviewLaunch overview) {
        int taskId() { return task.taskId; }
    }
    private final class Group {
        final WindowTransitionGroup<Owned> barrier = new WindowTransitionGroup<>(
            this::release, (member, reason) -> member.lease.finish(reason));
        final java.util.ArrayList<Runnable> drained = new java.util.ArrayList<>();
        Owned backdropOwner;
        float finishedPlatformInset = Float.NaN;
        WallpaperMirror.Lease wallpaperMirror;
        GestureHandoff handoff;
        final java.util.LinkedHashMap<Owned, TransitionLease.Reason> pendingRelease = new java.util.LinkedHashMap<>();
        boolean releaseQueued;
        List<Owned> members() { return barrier.members(); }
        void finish(Owned member, TransitionLease.Reason reason) {
            member.visualDone = true;
            if (member == backdropOwner)
                finishedPlatformInset = reason == TransitionLease.Reason.FINISHED && !member.consumed &&
                    !member.superseded && member.presented != null && member.presented.committed() != null ?
                    (member.compositorWallpaper ? 0f : member.presented.wallpaperInset()) : Float.NaN;
            main.removeCallbacks(member.timeout);
            barrier.finish(member, reason);
        }
        void release(Owned member, TransitionLease.Reason reason) {
            pendingRelease.put(member, reason);
            if (releaseQueued) return;
            releaseQueued = true;
            member.shell.execute(this::releaseBatch);
        }
        void releaseBatch() {
            releaseQueued = false;
            var batch = new java.util.LinkedHashMap<>(pendingRelease);
            pendingRelease.clear();
            int[] remaining = {batch.size()};
            Runnable ready = () -> {
                if (--remaining[0] != 0) return;
                // Preserve the barrier's children-first, root-last cleanup order.
                batch.forEach((member, reason) -> member.completeNow(reason));
                if (active.values().stream().noneMatch(value -> value.group == this)) {
                    var callbacks = List.copyOf(drained); drained.clear();
                    for (Runnable callback : callbacks) callback.run();
                }
            };
            boolean revealHome = handoff == null && batch.entrySet().stream().anyMatch(entry ->
                entry.getValue() == TransitionLease.Reason.FINISHED && entry.getKey().atHomeIcon() &&
                !entry.getKey().superseded && !entry.getKey().consumed);
            batch.forEach((member, reason) -> {
                // Release superseded/opening leases in the same batch too: a second lease
                // for this package must not keep HOME hidden underneath the last artwork.
                if (revealHome && member.homeIcons != null)
                    member.homeIcons.handoff(ready);
                else ready.run();
            });
        }
        void compact() {
            for (Owned member : members())
                if (member != backdropOwner && member.mergedChild &&
                    member.visualDone && member.callbackDelivered && member.mergeConsumed)
                    barrier.retire(member);
        }
    }

    HomeTransitionController(Context context, Handler main, BridgeClient client) {
        this.context = context; this.main = main; this.client = client;
    }
    boolean animating() { return !active.isEmpty(); }
    ActivityManager.RunningTaskInfo openingTask() {
        // Only use the single current, validated opening target as the focus-lag fallback.
        if (active.size() != 1) return null;
        for (Owned owned : active.values())
            if (owned.candidate.opening() && !owned.lease.isDone()) return owned.candidate.task();
        return null;
    }
    boolean canOverlapGesture(int taskId) {
        if (!mergeLifecycleReady) return false;
        ActivityManager.RunningTaskInfo opening = openingTask();
        return opening != null && opening.taskId == taskId;
    }
    boolean supportsWallpaperMotion() { return lifecycleHooksReady; }
    void ready() { lifecycleHooksReady = true; }
    void mergeLifecycleReady() { mergeLifecycleReady = true; }
    void mergedFinish(IBinder token, SurfaceControl.Transaction finish) {
        Owned child = active.get(token);
        if (child == null || !child.mergedChild) return;
        if (finish == null) { child.group.barrier.abort(TransitionLease.Reason.CANCELLED); return; }
        child.finishTransaction = finish;
        child.mergeConsumed = true;
    }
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
            tickets.entrySet().removeIf(entry -> now - entry.getValue().time() > 1500);
            if (tickets.size() >= 8) return false;
            tickets.put(time, new Ticket(name, userId, new Rect(icon), time));
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return false;
        }
        return true;
    }
    synchronized android.os.Bundle prepareShortcut(String pkg, String key, android.os.UserHandle user, Rect icon, long time) {
        validateIcon(icon);
        long now = SystemClock.uptimeMillis();
        if (!ShortcutIcon.valid(key) || !Protocol.bounded(pkg, 256).matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+") ||
            user == null || time <= 0 || time > now || now - time > 1000)
            throw new IllegalArgumentException("Invalid shortcut launch");
        if (!lifecycleHooksReady || !client.canAnimate() || !selectedHome() || !active.isEmpty() ||
            !user.equals(android.os.Process.myUserHandle()) || !icon.equals(targets.get(key)) ||
            !artworks.containsKey(key)) return null;
        return shortcuts.prepare(pkg, key, time);
    }
    synchronized String iconKey(ActivityManager.RunningTaskInfo task) {
        String pkg = task.baseActivity.getPackageName();
        return shortcuts.returning(task, pkg);
    }
    private static String targetKey(String component) {
        if (ShortcutIcon.valid(component)) return component;
        ComponentName name = ComponentName.unflattenFromString(Protocol.bounded(component, 512));
        if (name == null) throw new IllegalArgumentException("Invalid component");
        return name.getPackageName();
    }
    synchronized void setHomeTargets(String[] components, Rect[] icons) {
        if (components == null || icons == null || components.length != icons.length || components.length > 128)
            throw new IllegalArgumentException("Invalid HOME targets");
        Map<String, Rect> next = new HashMap<>();
        for (int i = 0; i < components.length; i++) {
            validateIcon(icons[i]);
            next.put(targetKey(components[i]), new Rect(icons[i]));
        }
        for (var entry : next.entrySet())
            if (!entry.getValue().equals(launchedTargets.get(entry.getKey())))
                launchedTargets.remove(entry.getKey());
        shortcuts.retain(next.keySet());
        targets = Map.copyOf(next);
        launchedTargets.keySet().retainAll(next.keySet());
    }
    synchronized void setHomeIconArtwork(String component, android.graphics.Bitmap artwork) {
        String key = targetKey(component);
        if(artwork==null || artwork.isRecycled() || artwork.isMutable() ||
            artwork.getConfig()!=android.graphics.Bitmap.Config.ARGB_8888 ||
            artwork.getWidth()!=dev.ioncher.bridge.IconArtworkSpec.SIZE ||
            artwork.getHeight()!=dev.ioncher.bridge.IconArtworkSpec.SIZE ||
            artwork.getAllocationByteCount()>dev.ioncher.bridge.IconArtworkSpec.MAX_BYTES)
            throw new IllegalArgumentException("Invalid HOME artwork");
        // Bitmap isn't a surface capability. Keep a private immutable copy, bounded by count.
        android.graphics.Bitmap image=artwork.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
        if(image==null) throw new IllegalArgumentException("HOME artwork copy unavailable");
        artworks.put(key,image);
        while(artworks.size()>dev.ioncher.bridge.IconArtworkSpec.MAX_ENTRIES)
            artworks.remove(artworks.keySet().iterator().next());
    }
    synchronized android.graphics.Bitmap iconArtwork(String app) { return artworks.get(app); }
    synchronized void clearTargets() { cancelOverview(); shortcuts.clear(); tickets.clear(); targets = Map.of(); launchedTargets.clear(); artworks.clear(); }
    synchronized Rect iconTarget(String app) {
        Rect icon = launchedTargets.getOrDefault(app, targets.get(app));
        return icon == null ? null : new Rect(icon);
    }
    synchronized ComponentName preparedComponent(long time) {
        Ticket ticket = tickets.get(time);
        return ticket == null ? null : ticket.component();
    }
    synchronized void cancelLaunch(long time) {
        shortcuts.cancel(time);
        tickets.remove(time);
    }
    private final class Owned {
        final IBinder token;
        final long id;
        final Candidate candidate;
        final SurfaceControl wrapper;
        final Method remove, corners;
        final AnimationSettings settings;
        final BackdropBlur blur;
        final Object callback;
        final Method finish;
        SurfaceControl.Transaction finishTransaction;
        final TransitionLease lease;
        final Runnable timeout;
        final Executor shell;
        final Executor frameExecutor;
        SurfaceControl appLeash, appRoot;
        private record Backdrop(SurfaceControl leash, SurfaceControl wrapper, Point offset) {}
        final java.util.ArrayList<Backdrop> backdrops = new java.util.ArrayList<>();
        SurfaceControl blurLayer;
        boolean mirroredWallpaper, compositorWallpaper;
        SurfaceControl homeWrapper;
        TransitionIcon icon;
        ShellWindowMotion localMotion;
        ShellHomeIcons homeIcons;
        int animationLayer;
        volatile boolean consumed;
        volatile boolean visualDone;
        boolean superseded;
        boolean leashTransferred;
        boolean mergedChild;
        boolean mergeConsumed;
        boolean callbackDelivered;
        Group group;
        boolean restored;
        private record Frame(RectF bounds, float alpha, float depth, float radius, float wallpaperInset, IFrameCommit committed) {}
        private Frame presented;
        Owned(IBinder token, long id, Candidate candidate, SurfaceControl wrapper,
              Method remove, Object callback, Method finish, SurfaceControl.Transaction finishTx,
              Executor shell, Executor frameExecutor, AnimationSettings settings) throws ReflectiveOperationException {
            this.token = token; this.id = id; this.candidate = candidate; this.wrapper = wrapper;
            this.remove = remove; this.callback = callback; this.finish = finish;
            this.finishTransaction = finishTx; this.shell = shell; this.frameExecutor = frameExecutor;
            appLeash = candidate.leash(); appRoot = candidate.root();
            corners = SurfaceControl.Transaction.class.getMethod("setCornerRadius", SurfaceControl.class, float.class);
            this.settings = settings;
            blur = new BackdropBlur(candidate.homeBounds(), context.getResources().getDisplayMetrics().density,
                settings.blurOpacity());
            lease = new TransitionLease(shell, this::complete);
            timeout = () -> lease.finish(TransitionLease.Reason.TIMEOUT);
        }
        void applyFrame(Frame frame) {
            if (lease.isDone() || superseded) return;
            float d = candidate.overview() == null ? frame.depth() : 0f;
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                if (wrapper.isValid()) SurfaceFrames.apply(tx, wrapper, candidate.bounds(),
                    frame.bounds(), icon != null ? frame.alpha() : 1f, frame.radius(), 0, 0, corners);
                if (icon != null) icon.frame(tx, frame.bounds(), 1f - frame.alpha(), 0, 0,
                    Math.min(candidate.icon().width(), candidate.icon().height()));
                if (homeWrapper != null && homeWrapper.isValid()) {
                    Rect home = candidate.homeBounds();
                    float scale = 1f - .12f * d;
                    tx.setScale(homeWrapper, scale, scale)
                        .setPosition(homeWrapper, home.left + home.width() * (1f - scale) / 2,
                            home.top + home.height() * (1f - scale) / 2);
                    homeIcons.frame(tx, homeWrapper, 1f - .18f * d);
                }
                if (group.backdropOwner == this) {
                    float inset = frame.wallpaperInset();
                    compositorWallpaper = false;
                    for (Backdrop backdrop : backdrops) if (backdrop.wrapper().isValid()) {
                        wallpaperFrame(tx, backdrop, inset);
                        compositorWallpaper = true;
                    }
                    if (mirroredWallpaper)
                        compositorWallpaper = group.wallpaperMirror.frame(tx, candidate.homeBounds(), inset);
                    client.wallpaperInset(compositorWallpaper ? 0f : inset);
                }
                if (blurLayer != null && blurLayer.isValid()) blur.applyOpacity(tx, blurLayer, d);
                if (frame.committed() != null) tx.addTransactionCommittedListener(frameExecutor, () -> {
                    if (lease.isDone()) return;
                    try { frame.committed().committed(id); }
                    catch (android.os.RemoteException error) { lease.finish(TransitionLease.Reason.CLIENT_DIED); }
                });
                tx.apply();
                synchronized (this) {
                    presented = frame;
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                lease.finish(TransitionLease.Reason.CANCELLED);
            }
        }
        void wallpaperFrame(SurfaceControl.Transaction tx, Backdrop backdrop, float inset) {
            Rect home = candidate.homeBounds();
            WallpaperZoom.apply(tx, backdrop.wrapper(), inset, backdrop.offset().x, backdrop.offset().y,
                home.exactCenterX(), home.exactCenterY());
        }
        void reset(SurfaceControl.Transaction tx) throws ReflectiveOperationException {
            if (!leashTransferred && appLeash.isValid() && appRoot.isValid())
                tx.reparent(appLeash, appRoot)
                    .setPosition(appLeash, candidate.offset().x, candidate.offset().y);
            if (wrapper.isValid()) remove.invoke(tx, wrapper);
            resetBackdrop(tx);
            if (icon != null) icon.remove(tx);
        }
        void resetBackdrop(SurfaceControl.Transaction tx) throws ReflectiveOperationException {
            if (mirroredWallpaper && group.wallpaperMirror != null) group.wallpaperMirror.hide(tx);
            mirroredWallpaper = false;
            if (homeWrapper != null) {
                if (candidate.home().isValid() && candidate.root().isValid())
                    tx.reparent(candidate.home(), candidate.root()).setPosition(candidate.home(),
                        candidate.homeBounds().left, candidate.homeBounds().top);
                if (homeWrapper.isValid()) remove.invoke(tx, homeWrapper);
                homeWrapper.release();
                homeWrapper = null;
            }
            for (Backdrop backdrop : backdrops) {
                if (backdrop.leash().isValid() && candidate.root().isValid())
                    tx.reparent(backdrop.leash(), candidate.root())
                        .setPosition(backdrop.leash(), backdrop.offset().x, backdrop.offset().y);
                if (backdrop.wrapper().isValid()) remove.invoke(tx, backdrop.wrapper());
                backdrop.wrapper().release();
            }
            backdrops.clear();
            if (blurLayer != null) {
                if (blurLayer.isValid()) remove.invoke(tx, blurLayer);
                blurLayer.release();
                blurLayer = null;
            }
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
        synchronized boolean atHomeIcon() {
            // An admitted OPEN can be retargeted HOME by a later merged launch.
            // The immutable candidate direction no longer describes its terminal pose.
            return presented != null && presented.committed() != null && presented.alpha() == 0f &&
                presented.bounds().equals(new RectF(candidate.icon()));
        }
        void complete(TransitionLease.Reason reason) {
            group.finish(this, reason);
        }
        void completeNow(TransitionLease.Reason reason) {
            if (localMotion != null) localMotion.close();
            client.windowMotionState(id, false);
            active.remove(token, this);
            main.removeCallbacks(timeout);
            client.cancel(id);
            // The playing root is released last, after all merged backdrop writers stop.
            if (!mergedChild && group.wallpaperMirror != null) {
                group.wallpaperMirror.close();
                group.wallpaperMirror = null;
            }
            if (active.isEmpty() && (group.handoff == null || !group.handoff.hasMotion()))
                client.wallpaperInset(reason == TransitionLease.Reason.FINISHED && Float.isFinite(group.finishedPlatformInset) ?
                    group.finishedPlatformInset : 0f);
            try {
                if (homeIcons != null) homeIcons.releaseAfter(consumed ? null : finishTransaction);
                if (!restored) restoreInto(consumed ? null : finishTransaction);
                if (!mergedChild && group.handoff != null && !consumed) {
                    var members = group.members();
                    SurfaceControl.Transaction finalTx = members.get(members.size() - 1).finishTransaction;
                    if (finalTx != null) group.handoff.applyFinal(finalTx);
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w("IoncherHook", "Surface restore failed; finishing transition", error);
            } finally {
                Log.i("IoncherHook", "Window transition completed; opening=" + candidate.opening() +
                    ", reason=" + reason);
                OverviewLaunch overview = candidate.overview();
                boolean waitingForHide = overview != null && !consumed && !callbackDelivered &&
                    reason == TransitionLease.Reason.FINISHED && group.handoff == null &&
                    overview.finishAfterCommit(finishTransaction, frameExecutor);
                if (!consumed && !callbackDelivered) {
                    try { acknowledge(); }
                    catch (ReflectiveOperationException error) { Log.e("IoncherHook", "Shell completion failed", error); }
                }
                if (overview != null && !waitingForHide) overview.finish();
                wrapper.release();
                for (Backdrop backdrop : backdrops) backdrop.wrapper().release();
                if (blurLayer != null) blurLayer.release();
                if (homeWrapper != null) homeWrapper.release();
                if (icon != null) icon.layer.release();
            }
        }
        void acknowledge() throws ReflectiveOperationException {
            if (callbackDelivered) return;
            callbackDelivered = true;
            finish.invoke(callback, new Object[finish.getParameterCount()]);
        }
    }
    private void prepareIcon(Owned session) {
        // Capture immutable artwork before queuing: another alias launch may replace
        // the package cache while this transition's worker is still preparing its layer.
        android.graphics.Bitmap image = client.iconArtwork(session.candidate.app());
        android.os.Parcel parcel = android.os.Parcel.obtain();
        SurfaceControl parent;
        try {
            session.candidate.root().writeToParcel(parcel, 0); parcel.setDataPosition(0);
            parent = SurfaceControl.CREATOR.createFromParcel(parcel);
        } finally { parcel.recycle(); }
        client.artwork(() -> {
            TransitionIcon prepared = null;
            try { if (!session.lease.isDone() && parent.isValid()) prepared =
                TransitionIcon.create(image, parent); }
            catch (Exception unavailable) { Log.w("IoncherHook", "Window icon unavailable", unavailable); }
            finally { parent.release(); }
            TransitionIcon artwork = prepared;
            if (artwork == null) return;
            session.frameExecutor.execute(() -> {
                if (session.lease.isDone() || session.superseded) {
                    try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                        artwork.remove(tx); tx.apply();
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        Log.w("IoncherHook", "Late window icon cleanup failed", error);
                    } finally { artwork.layer.release(); }
                    return;
                }
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    tx.setLayer(artwork.layer, session.animationLayer - 1);
                    Owned.Frame pose = session.presented;
                    if (pose != null) artwork.frame(tx, pose.bounds(), 1f - pose.alpha(), 0, 0,
                        Math.min(session.candidate.icon().width(), session.candidate.icon().height()));
                    tx.apply(); session.icon = artwork;
                } catch (RuntimeException failure) { artwork.layer.release(); }
            });
        });
    }
    boolean tryStart(Object handler, Object[] args) {
        return tryStart(handler, args, null);
    }
    private boolean tryStart(Object handler, Object[] args, Owned parent) {
        if (!lifecycleHooksReady || active.size() >= 8 || !client.canAnimate() ||
            !ValueAnimator.areAnimatorsEnabled()) return false;
        if (parent == null && !active.isEmpty()) return false;
        Owned owned = null;
        SurfaceControl wrapper = null;
        boolean claimed = false;
        try {
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked() || !selectedHome()) return false;
            Candidate candidate = candidate(args[1], parent);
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
            android.os.Looper shellLooper = android.os.Looper.myLooper();
            if (shellLooper == null) return false;
            wrapper = (SurfaceControl) builderType.getMethod("build").invoke(builder);
            // Always enqueue completion, even if called on Shell's main looper during admission.
            Handler shellQueue = new Handler(shellLooper);
            Executor deferredShell = command -> {
                if (!shellQueue.post(command)) throw new java.util.concurrent.RejectedExecutionException("Shell looper stopped");
            };
            owned = new Owned((IBinder) args[0], ids.incrementAndGet(), candidate, wrapper,
                remove, callback, finish, finishTx, deferredShell, shell,
                parent == null ? client.animationSettings() : parent.settings);
            owned.group = parent == null ? new Group() : parent.group;
            owned.mergedChild = parent != null;
            if (owned.group.barrier.closed()) { discard(wrapper, remove); return false; }
            Owned session = owned;
            float initialDepth = candidate.opening() ? 0f : 1f;
            float initialInset = candidate.opening() ? 0f : owned.settings.closingInset();
            float initialInsetVelocity = 0f, initialBlurVelocity = 0f;
            if (parent != null && parent.group.backdropOwner != null) {
                Owned backdrop = parent.group.backdropOwner;
                synchronized (backdrop) {
                    if (backdrop.presented != null) {
                        initialDepth = backdrop.presented.depth();
                        // A merged transition starts where the preceding frame left the backdrop.
                        initialInset = backdrop.presented.wallpaperInset();
                        if (backdrop.localMotion != null) {
                            initialInsetVelocity = backdrop.localMotion.wallpaperVelocity();
                            initialBlurVelocity = (float) backdrop.localMotion.snapshot()[11];
                        }
                    }
                }
            }
            if (active.putIfAbsent(owned.token, owned) != null) { discard(wrapper, remove); return false; }
            if (!main.postDelayed(owned.timeout, 900)) {
                active.remove(owned.token, owned); discard(wrapper, remove); return false;
            }
            if (!owned.group.barrier.add(owned)) {
                main.removeCallbacks(owned.timeout);
                active.remove(owned.token, owned); discard(wrapper, remove); return false;
            }
            if (candidate.overview() != null && !candidate.overview().claim()) {
                main.removeCallbacks(owned.timeout);
                active.remove(owned.token, owned);
                discard(wrapper, remove);
                return false;
            }
            owned.group.backdropOwner = owned;
            claimed = true;
            owned.homeIcons = new ShellHomeIcons(client, owned.id, false, !candidate.opening(), shell,
                () -> session.lease.finish(TransitionLease.Reason.CANCELLED));
            owned.homeIcons.hide(candidate.overview() == null ? new String[]{candidate.app()} : new String[0]);
            owned.homeWrapper = buildLayer(candidate.root(), "Ioncher home motion", false);
            if (parent != null) {
                // Transfer shared HOME/backdrop ownership. Never have two writers for them.
                for (Owned previous : owned.group.members()) if (previous != owned)
                    previous.resetBackdrop(start);
                // Merging can give a pausing task a new Shell leash. Keep the live task
                // under its existing motion wrapper rather than animating an empty parent.
                for (Object change : (List<?>) call(args[1], "getChanges")) {
                    ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
                    if (task == null || task.taskId == candidate.taskId()) continue;
                    for (Owned previous : owned.group.members())
                        if (previous != owned && !previous.superseded && previous.candidate.taskId() == task.taskId) {
                            SurfaceControl nextLeash = (SurfaceControl) call(change, "getLeash");
                            if (!nextLeash.isValid()) throw new IllegalStateException("Invalid merged app leash");
                            start.reparent(previous.wrapper, candidate.root())
                                .reparent(nextLeash, previous.wrapper).setPosition(nextLeash, 0, 0)
                                .setScale(nextLeash, 1f, 1f).setAlpha(nextLeash, 1f).setVisibility(nextLeash, true);
                            previous.appLeash = nextLeash; previous.appRoot = candidate.root();
                        }
                }
                if (candidate.opening()) for (Owned previous : owned.group.members())
                    if (previous != owned && previous.candidate.taskId() != candidate.taskId() &&
                        !previous.visualDone && !previous.superseded && previous.candidate.opening()) {
                        start.setVisibility(previous.appLeash, true);
                        if (previous.localMotion != null) previous.localMotion.retarget(false);
                    }
            }
            int layer = 100 + owned.group.members().size() * 2;
            owned.animationLayer = layer;
            start.setVisibility(candidate.root(), true)
                .reparent(candidate.leash(), wrapper).setPosition(candidate.leash(), 0, 0)
                .setAlpha(candidate.leash(), 1f).setVisibility(candidate.leash(), true)
                .setAlpha(candidate.home(), 1f).setVisibility(candidate.home(), true)
                .setScale(candidate.leash(), 1f, 1f)
                .setPosition(wrapper, candidate.bounds().left, candidate.bounds().top)
                .setLayer(wrapper, layer).setVisibility(wrapper, true);
            if (owned.icon != null) {
                start.setLayer(owned.icon.layer, layer - 1);
                owned.icon.frame(start, new RectF(candidate.icon()), candidate.opening() ? 1f : 0f, 0, 0);
            }
            Rect homeBounds = candidate.homeBounds();
            float homeScale = 1f - .12f * initialDepth;
            start.reparent(candidate.home(), owned.homeWrapper).setPosition(candidate.home(), 0, 0)
                .setLayer(owned.homeWrapper, 50).setVisibility(owned.homeWrapper, true)
                .setScale(owned.homeWrapper, homeScale, homeScale)
                .setPosition(owned.homeWrapper, homeBounds.left + homeBounds.width() * (1f - homeScale) / 2,
                    homeBounds.top + homeBounds.height() * (1f - homeScale) / 2);
            owned.homeIcons.frame(start, owned.homeWrapper, 1f - .18f * initialDepth);
            for (Wallpaper wallpaper : candidate.wallpapers()) {
                SurfaceControl backdrop = buildLayer(candidate.root(), "Ioncher wallpaper motion", false);
                Owned.Backdrop wallpaperBackdrop = new Owned.Backdrop(wallpaper.leash(), backdrop, wallpaper.offset());
                owned.backdrops.add(wallpaperBackdrop);
                start.reparent(wallpaper.leash(), backdrop).setPosition(wallpaper.leash(), 0, 0)
                    .setLayer(backdrop, wallpaper.layer()).setVisibility(backdrop, true);
                owned.wallpaperFrame(start, wallpaperBackdrop, initialInset);
            }
            // The wallpaper commonly stays outside TransitionInfo. Blur must still cover
            // HOME and the real wallpaper below it, while leaving the app/icon above sharp.
            owned.blurLayer = buildLayer(candidate.root(), "Ioncher backdrop blur", true);
            start.setLayer(owned.blurLayer, 60).setCrop(owned.blurLayer, homeBounds)
                .setAlpha(owned.blurLayer, 1f).setVisibility(owned.blurLayer, true);
            owned.blur.applyOpacity(start, owned.blurLayer, initialDepth);
            if (owned.backdrops.isEmpty()) {
                if (owned.group.wallpaperMirror == null) owned.group.wallpaperMirror = client.borrowWallpaperMirror();
                if (owned.group.wallpaperMirror != null)
                    owned.mirroredWallpaper = owned.group.wallpaperMirror.attach(start, candidate.root(), -1,
                        homeBounds, initialInset);
            }
            owned.compositorWallpaper = owned.mirroredWallpaper || !owned.backdrops.isEmpty();
            client.wallpaperInset(owned.compositorWallpaper ? 0f : initialInset);
            if (candidate.opening() && candidate.overview() == null) {
                Rect bounds = candidate.bounds(), icon = candidate.icon();
                float scale = Math.max((float) icon.width() / bounds.width(), (float) icon.height() / bounds.height());
                int w = Math.round(icon.width() / scale), h = Math.round(icon.height() / scale);
                int x = (bounds.width() - w) / 2, y = (bounds.height() - h) / 2;
                start.setScale(wrapper, scale, scale)
                    .setCrop(wrapper, new Rect(x, y, x + w, y + h))
                    .setPosition(wrapper, icon.left - x * scale, icon.top - y * scale)
                    .setAlpha(wrapper, 0f);
                owned.corners.invoke(start, wrapper, Math.min(w, h) * .22f);
            }
            if (candidate.overview() != null)
                SurfaceFrames.apply(start, wrapper, candidate.bounds(), new RectF(candidate.icon()),
                    1f, candidate.overview().radius, 0, 0, owned.corners);
            Owned.Frame initialFrame = new Owned.Frame(
                new RectF(candidate.opening() ? candidate.icon() : candidate.bounds()),
                candidate.overview() != null ? 1f : candidate.opening() ? 0f : 1f, initialDepth,
                candidate.overview() != null ? candidate.overview().radius :
                    candidate.opening() ? Math.min(candidate.icon().width(), candidate.icon().height()) * .22f : 0f,
                initialInset, null);
            double[] initialMotion = null;
            if (parent != null) {
                initialMotion = new double[14];
                Owned prior = null;
                for (Owned member : owned.group.members())
                    if (member != owned && member.candidate.taskId() == candidate.taskId()) prior = member;
                if (prior != null) {
                    Owned.Frame pose;
                    synchronized (prior) { pose = prior.presented; }
                    // Keep the already prepared artwork in the same compositor transaction
                    // as the new wrapper; never drop an in-flight icon back into HOME.
                    if (prior.icon != null && prior.icon.layer.isValid()) {
                        owned.icon = prior.icon;
                        start.reparent(owned.icon.layer, candidate.root()).setLayer(owned.icon.layer, layer - 1);
                        prior.icon = null;
                    }
                    if (pose != null) {
                        float alpha = owned.icon != null ? pose.alpha() : 1f;
                        initialFrame = new Owned.Frame(new RectF(pose.bounds()), alpha,
                            initialDepth, pose.radius(), initialInset, null);
                        SurfaceFrames.apply(start, wrapper, candidate.bounds(), pose.bounds(),
                            alpha, pose.radius(), 0, 0, owned.corners);
                        if (owned.icon != null)
                            owned.icon.frame(start, pose.bounds(), 1f - alpha, 0, 0,
                                Math.min(candidate.icon().width(), candidate.icon().height()));
                        if (prior.localMotion != null) {
                            double[] outgoing = prior.localMotion.snapshot();
                            for (int i = 0; i < 4; i++) initialMotion[i * 2 + 1] = outgoing[i * 2 + 1];
                        }
                    }
                    start.setAlpha(prior.wrapper, 0f);
                    if (prior.icon != null) start.setAlpha(prior.icon.layer, 0f);
                    prior.superseded = true;
                    if (prior.localMotion != null) prior.localMotion.close();
                    prior.leashTransferred = (Boolean) SurfaceControl.class
                        .getMethod("isSameSurface", SurfaceControl.class).invoke(prior.appLeash, candidate.leash());
                    prior.lease.finish(TransitionLease.Reason.FINISHED);
                }
                double[] values = channels(initialFrame);
                for (int i = 0; i < 7; i++) initialMotion[i * 2] = values[i];
                initialMotion[11] = initialBlurVelocity;
            }
            start.apply();
            if (owned.icon == null && candidate.overview() == null) prepareIcon(owned);
            synchronized (owned) {
                owned.presented = initialFrame;
            }
            if (candidate.opening() && candidate.overview() == null) synchronized (this) {
                launchedTargets.put(candidate.app(), new Rect(candidate.icon()));
                while (launchedTargets.size() > 128)
                    launchedTargets.remove(launchedTargets.keySet().iterator().next());
            }
            ShellWindowMotion.Output output = new ShellWindowMotion.Output() {
                @Override public void frame(RectF bounds,float alpha,float depth,float radius,float wallpaperInset,IFrameCommit committed) {
                    session.applyFrame(new Owned.Frame(new RectF(bounds),alpha,depth,radius,wallpaperInset,committed));
                }
                @Override public void complete() { session.lease.finish(TransitionLease.Reason.FINISHED); }
                @Override public void failed() { session.lease.finish(TransitionLease.Reason.CANCELLED); }
            };
            owned.localMotion = candidate.overview() != null ?
                ShellWindowMotion.fromOverview(candidate.bounds(), candidate.icon(), candidate.overview().radius, owned.settings, output) :
                new ShellWindowMotion(candidate.bounds(), candidate.icon(), candidate.opening(), initialMotion,
                    initialInset, initialInsetVelocity, parent != null, owned.settings, output);
            client.windowMotionState(owned.id, true);
            owned.localMotion.start();
            Log.i("IoncherHook", "Window transition owned; opening=" + candidate.opening() +
                ", overview=" + (candidate.overview() != null));
            if (parent != null) {
                // onMerged retains TransitionInfo surfaces until the playing root finishes.
                // Acknowledge now so the next transition can enter the same group.
                owned.acknowledge();
            }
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
    private static double[] channels(Owned.Frame frame) {
        return new double[]{frame.bounds().left, frame.bounds().top, frame.bounds().right,
            frame.bounds().bottom, frame.alpha(), frame.depth(), frame.radius()};
    }
    void clientDied() { cancelOverview(); for (Owned s : active.values()) s.lease.finish(TransitionLease.Reason.CLIENT_DIED); }
    void finishForGesture(boolean preserve, java.util.function.Consumer<GestureHandoff> completed) {
        Owned owner = active.values().stream().findFirst().orElse(null);
        if (owner == null) { completed.accept(new GestureHandoff()); return; }
        owner.frameExecutor.execute(() -> {
            GestureHandoff handoff = new GestureHandoff();
            if (active.values().stream().noneMatch(value -> value.group == owner.group)) {
                completed.accept(handoff); return;
            }
            if (preserve) {
                handoff = captureForGesture(owner.group);
                if (handoff.hasMotion()) transferBackdrop(owner.group, handoff);
            }
            owner.group.handoff = handoff;
            final GestureHandoff ready = handoff;
            owner.group.drained.add(() -> completed.accept(ready));
            owner.group.barrier.abort(TransitionLease.Reason.FINISHED);
        });
    }
    private GestureHandoff captureForGesture(Group group) {
        GestureHandoff handoff = new GestureHandoff();
        try {
            for (Owned member : group.members()) {
                synchronized (member) {
                    if (member.superseded || member.visualDone || member.presented == null) continue;
                    Owned.Frame frame = member.presented;
                    double[] motion = member.localMotion != null ? member.localMotion.snapshot() : new double[14];
                    double[] values = channels(frame);
                    for (int i = 0; i < 7; i++) motion[i * 2] = values[i];
                    // Without exact artwork, the submitted app layer is opaque.
                    if (member.icon == null) { motion[8] = 1; motion[9] = 0; }
                    Rect target = member.candidate.icon();
                    if (member.candidate.overview() != null) {
                        // A card is an opening origin, never the next HOME icon endpoint.
                        target = iconTarget(member.candidate.app());
                        if (target == null) {
                            Rect bounds = member.candidate.bounds();
                            int w = Math.max(1, Math.round(bounds.width() * .16f));
                            int h = Math.max(1, Math.round(bounds.height() * .16f));
                            target = new Rect(bounds.centerX() - w / 2, bounds.bottom - h,
                                bounds.centerX() - w / 2 + w, bounds.bottom);
                        }
                    }
                    handoff.add(member.candidate.taskId(), member.candidate.bounds(), member.appLeash, motion, target);
                }
            }
            Owned backdrop = group.backdropOwner;
            if (handoff.hasMotion() && backdrop != null) {
                handoff.home(backdrop.candidate.home(), backdrop.candidate.homeBounds());
                synchronized (backdrop) {
                    if (backdrop.presented != null) {
                        ShellWindowMotion motion = backdrop.localMotion;
                        handoff.backdrop(backdrop.presented.depth(), backdrop.presented.wallpaperInset(),
                            motion == null ? 0f : (float) motion.snapshot()[11],
                            motion == null ? 0f : motion.wallpaperVelocity());
                    }
                }
            }
        } catch (RuntimeException error) {
            handoff.clear();
            Log.w("IoncherHook", "Pose capture failed; restoring platform endpoint", error);
        }
        if (handoff.hasMotion()) for (Owned member : group.members()) {
            member.superseded = true;
            if (member.localMotion != null) member.localMotion.close();
        }
        return handoff;
    }
    private void transferBackdrop(Group group, GestureHandoff handoff) {
        if (group.members().size() == 1) {
            Owned member = group.members().get(0);
            if (handoff.contains(member.candidate.taskId())) {
                handoff.artwork(member.candidate.taskId(), member.icon, member.homeIcons);
                member.icon = null;
                member.homeIcons = null;
            }
        }
        Owned backdrop = group.backdropOwner;
        if (backdrop == null || backdrop.blurLayer == null || !backdrop.blurLayer.isValid() ||
            backdrop.candidate.homeBounds().left != 0 || backdrop.candidate.homeBounds().top != 0) return;
        WallpaperMirror.Lease mirror = backdrop.mirroredWallpaper ? group.wallpaperMirror : null;
        handoff.layers(backdrop.blur, backdrop.blurLayer, mirror);
        backdrop.blurLayer = null;
        if (mirror != null) {
            backdrop.mirroredWallpaper = false;
            group.wallpaperMirror = null;
        }
    }
    void yieldToGesture(Object info, IBinder mergeTarget, InteractiveRecents.PendingGesture gesture) {
        Owned parent = active.get(mergeTarget);
        if (parent == null || parent.group.barrier.closed()) return;
        Group group = parent.group;
        Candidate candidate = parent.candidate;
        boolean compatible = gesture.taskId() == candidate.taskId() && group.members().size() == 1 &&
            matchesGesture(info, gesture.taskId(), parent.appLeash, candidate.home());
        GestureHandoff handoff = compatible ? captureForGesture(group) : new GestureHandoff();
        if (handoff.hasMotion()) handoff.bindIncoming(info);
        if (handoff.hasMotion() && gesture.install().test(handoff)) {
            group.handoff = handoff;
            transferBackdrop(group, handoff);
        } else handoff.clear();
        // Only the old transition finishes here. The queued Recents request still starts through Shell.
        group.barrier.abort(TransitionLease.Reason.FINISHED);
    }
    static boolean matchesGesture(Object info, int taskId, SurfaceControl outgoingApp, SurfaceControl outgoingHome) {
        // An authenticated pending Recents token is checked by the caller. Allow only its
        // animation flag (AOSP TRANSIT_FLAG_IS_RECENTS), never keyguard/sync/display changes.
        try {
            if ((Integer) call(info, "getRootCount") != 1 || ((Integer) call(info, "getFlags") & ~(1 << 7)) != 0)
                return false;
            Object root = info.getClass().getMethod("getRoot", int.class).invoke(info, 0);
            Point offset = (Point) call(root, "getOffset");
            if ((Integer) call(root, "getDisplayId") != 0 || offset.x != 0 || offset.y != 0) return false;
            List<?> changes = (List<?>) call(info, "getChanges");
            if (changes.size() > 64) return false;
            Method same = SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class);
            boolean app = false, home = false;
            for (Object change : changes) {
                if (!call(change, "getStartRotation").equals(call(change, "getEndRotation"))) return false;
                ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
                if (task == null) continue;
                if (!PipTaskPolicy.fullscreenTransition(task)) return false;
                if (task.taskId == taskId) {
                    int mode = (Integer) call(change, "getMode");
                    if (app || (mode != 2 && mode != 4) ||
                        !(Boolean) same.invoke(outgoingApp, (SurfaceControl) call(change, "getLeash"))) return false;
                    app = true;
                } else if (task.baseActivity != null && Protocol.LAUNCHER_PACKAGE.equals(task.baseActivity.getPackageName())) {
                    if (home || !(Boolean) same.invoke(outgoingHome, (SurfaceControl) call(change, "getLeash"))) return false;
                    home = true;
                }
            }
            return app && home;
        } catch (Exception | LinkageError ignored) { return false; }
    }
    boolean tryMerge(Object handler, Object[] args) {
        Owned parent = active.get((IBinder) args[args.length - 2]);
        if (parent == null) return false;
        if (!mergeLifecycleReady || parent.candidate.overview() != null) {
            // Card origins must not become close-to-icon targets on an unrelated launch.
            parent.group.barrier.abort(TransitionLease.Reason.CANCELLED); return false;
        }
        parent.group.compact();
        Owned queued = active.get((IBinder) args[0]);
        if (queued != null && queued.group == parent.group) return true;
        if (parent.group.barrier.closed() || parent.group.members().size() >= 8) {
            parent.group.barrier.abort(TransitionLease.Reason.CANCELLED); return false;
        }
        // A merge has no finish transaction. Keep cleanup in the playing parent's finish.
        Object[] start = new Object[]{args[0], args[1], args[2],
            parent.finishTransaction, args[args.length - 1]};
        boolean claimed = tryStart(handler, start, parent);
        if (!claimed) {
            // SLEEP/keyguard/unknown changes must not wait behind an owned animation.
            for (Owned member : parent.group.members())
                member.lease.finish(TransitionLease.Reason.CANCELLED);
        }
        return claimed;
    }
    void consumed(IBinder token, boolean aborted, SurfaceControl.Transaction finish) {
        Owned s = active.get(token);
        if (s != null) {
            if (s.mergedChild && !aborted) {
                // Each merged transition has its own final transaction. Putting every reset
                // into the playing root lets later Shell finals overwrite newer app geometry.
                s.mergeConsumed = true;
                if (finish != null) s.finishTransaction = finish;
                return;
            }
            s.group.barrier.closeAdmission();
            List<Owned> members = s.group.members();
            // An aborted merged child does not consume the playing root. That root
            // still owes Shell its normal completion callback after group cancellation.
            for (Owned member : members) member.consumed = !s.mergedChild || member == s;
            // Called on Shell's executor before the original callback can release info surfaces.
            for (Owned member : members) {
                try {
                    member.restoreInto(member == s || !s.mergedChild ? finish : member.finishTransaction);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    Log.w("IoncherHook", "Consumed transition restore failed", error);
                }
            }
            for (Owned member : members)
                member.lease.finish(TransitionLease.Reason.CONSUMED);
        }
    }
    private synchronized Candidate candidate(Object info, Owned parent) throws Exception {
        if (info == null) return null;
        int type = (Integer) call(info, "getType");
        if (type < 1 || type > 4 || (Integer) call(info, "getFlags") != 0 ||
            (Integer) call(info, "getRootCount") != 1) return null;
        List<?> changes = (List<?>) call(info, "getChanges");
        // A launch merged into an owned return can omit the already visible HOME target.
        // It still needs an independent app change and a matching one-use launch ticket.
        if (changes.size() < (parent == null ? 2 : 1) || changes.size() > 64) return null;
        Object root = info.getClass().getMethod("getRoot", int.class).invoke(info, 0);
        if ((Integer) call(root, "getDisplayId") != 0) return null;
        Point rootOffset = (Point) call(root, "getOffset");
        if (rootOffset.x != 0 || rootOffset.y != 0) return null;
        Object home = null, app = null;
        List<Object> appChanges = new java.util.ArrayList<>();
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
            // A pinned child/overlay is still a PiP transition even when not independent.
            ActivityManager.RunningTaskInfo changedTask = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
            if (changedTask != null && !PipTaskPolicy.fullscreenTransition(changedTask)) return null;
            if (!(Boolean) independent.invoke(null, change, info)) continue;
            if (call(change, "getParent") != null) return null;
            if ((flags & ~(1 | (1 << 10) | (1 << 20))) != 0) return null;
            ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
            if (task == null || task.baseActivity == null) return null;
            Object window = field(field(task, "configuration"), "windowConfiguration");
            if (!PipTaskPolicy.fullscreenTransition(task)) return null;
            int activityType = (Integer) call(window, "getActivityType");
            if (activityType == 2 && Protocol.LAUNCHER_PACKAGE.equals(task.baseActivity.getPackageName())) {
                if (home != null) return null;
                home = change;
            } else if (activityType == 1) {
                appChanges.add(change);
            } else return null;
        }
        if (appChanges.size() == 1) app = appChanges.get(0);
        else if (parent != null && appChanges.size() > 1) {
            for (Object change : appChanges) {
                int mode = (Integer) call(change, "getMode");
                ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(change, "getTaskInfo");
                boolean known = parent.group.members().stream()
                    .anyMatch(member -> member.candidate.taskId() == task.taskId);
                if ((mode == 2 || mode == 4 || mode == 6) && known) continue;
                if (app != null || (mode != 1 && mode != 3)) return null;
                app = change;
            }
        }
        if (app == null || (home == null && parent == null)) return null;
        int appMode = (Integer) call(app, "getMode");
        int homeMode = home == null ? 6 : (Integer) call(home, "getMode");
        boolean opening = appMode == 1 || appMode == 3;
        if (opening ? homeMode != 2 && homeMode != 4 && !(parent != null && homeMode == 6) :
            (appMode != 2 && appMode != 4) || (homeMode != 1 && homeMode != 3)) return null;
        Rect bounds = new Rect((Rect) call(app, opening ? "getEndAbsBounds" : "getStartAbsBounds"));
        if (bounds.width() < 1 || bounds.height() < 1 || bounds.width() > 16384 || bounds.height() > 16384) return null;
        ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo) call(app, "getTaskInfo");
        // The collected transition is fullscreen. PiP entry (pinned/CHANGE), rotation,
        // unsupported flags and extra independent windows were rejected above; saved
        // pictureInPictureParams must not disable an ordinary CLOSE/TO_BACK to HOME.
        int owner = (Integer) android.os.UserHandle.class.getMethod("getIdentifier")
            .invoke(android.os.Process.myUserHandle());
        if ((Integer) field(task, "userId") != owner) return null;
        ComponentName component = task.topActivity != null ? task.topActivity : task.baseActivity;
        String iconKey = component.getPackageName();
        Rect icon;
        OverviewLaunch overview = null;
        if (opening) {
            if (parent == null && overviewLaunch != null && overviewLaunch.matches(task)) {
                overview = overviewLaunch;
                icon = new Rect(overview.card);
            } else {
                long now = SystemClock.uptimeMillis();
                String shortcut = shortcuts.opening(task, now);
                if (shortcut != null) {
                    iconKey = shortcut;
                    icon = targets.get(shortcut);
                } else {
                    tickets.entrySet().removeIf(entry -> now - entry.getValue().time() > 1500);
                    Ticket pending = tickets.values().stream().filter(value ->
                        LaunchIdentity.matchesTask(value.component(), task) && value.userId() == owner)
                        .findFirst().orElse(null);
                    if (pending == null) return null;
                    shortcuts.normalLaunch(task.taskId);
                    icon = pending.icon();
                    tickets.remove(pending.time());
                }
            }
        } else {
            iconKey = shortcuts.returning(task, iconKey);
            icon = iconTarget(iconKey);
        }
        Rect display = context.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        if (icon == null || (overview == null ? !display.contains(icon) : !Rect.intersects(display, icon))) return null;
        SurfaceControl leash = (SurfaceControl) call(app, "getLeash");
        SurfaceControl rootLeash = (SurfaceControl) call(root, "getLeash");
        if (!leash.isValid() || !rootLeash.isValid()) return null;
        Candidate prior = parent == null ? null : parent.group.backdropOwner.candidate;
        SurfaceControl homeLeash = home == null ? prior.home() : (SurfaceControl) call(home, "getLeash");
        Rect homeBounds = home == null ? prior.homeBounds() :
            new Rect((Rect) call(home, opening ? "getStartAbsBounds" : "getEndAbsBounds"));
        if (!homeLeash.isValid() || homeBounds.isEmpty()) return null;
        return new Candidate(leash, homeLeash, rootLeash,
            bounds, new Point(bounds.left, bounds.top),
            iconKey, task, new Rect(icon), opening, List.copyOf(wallpapers),
            homeBounds, overview);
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
