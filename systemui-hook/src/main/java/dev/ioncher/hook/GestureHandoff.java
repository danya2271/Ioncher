package dev.ioncher.hook;

import android.app.ActivityManager;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Parcel;
import android.view.SurfaceControl;
import dev.ioncher.bridge.BackdropMotion;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shell-confined, short-lived pose transfer. Surface capabilities never leave SystemUI. */
final class GestureHandoff {
    private static final class Entry {
        final Rect source, icon;
        final SurfaceControl leash;
        final double[] motion;
        TransitionIcon artwork;
        Entry(Rect source, SurfaceControl leash, double[] motion, Rect icon) {
            this.source = source; this.leash = leash; this.motion = motion; this.icon = icon;
        }
        void release() {
            leash.release();
            if (artwork == null) return;
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                artwork.remove(tx);
                tx.apply();
            } catch (ReflectiveOperationException | RuntimeException ignored) { /* Shell also tears down the parent. */ }
            finally { artwork.layer.release(); artwork = null; }
        }
    }
    private final java.util.List<ShellHomeIcons> iconLeases = new java.util.ArrayList<>(1);
    private final Map<Integer, Entry> entries = new LinkedHashMap<>();
    private final java.util.Set<Integer> claimed = new java.util.HashSet<>();
    private SurfaceControl home;
    private Rect homeBounds;
    private Object incomingInfo;
    private BackdropLayers layers;
    record BackdropLayers(BackdropBlur blur, SurfaceControl layer, WallpaperMirror.Lease mirror, Rect viewport) {
        void seed(SurfaceControl.Transaction tx, SurfaceControl parent, float depth, float inset)
                throws ReflectiveOperationException {
            if (layer.isValid()) {
                tx.reparent(layer, parent).setLayer(layer, 1).setCrop(layer, viewport).setVisibility(layer, true);
                blur.applyOpacity(tx, layer, depth);
            }
            if (mirror != null) mirror.attach(tx, parent, -2, viewport, inset);
        }
        void close() {
            if (mirror != null) mirror.close();
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                if (layer.isValid()) {
                    SurfaceControlMethods.transaction("remove", SurfaceControl.class).invoke(tx, layer);
                    tx.apply();
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { /* Shell owns parent teardown. */ }
            finally { layer.release(); }
        }
    }
    void bindIncoming(Object info) { incomingInfo = info; }
    void layers(BackdropBlur blur, SurfaceControl layer, WallpaperMirror.Lease mirror) {
        layers = new BackdropLayers(blur, layer, mirror, new Rect(homeBounds));
    }
    BackdropLayers takeLayers(SurfaceControl original) throws ReflectiveOperationException {
        if (layers == null || home == null || !sameSurface(home, original)) return null;
        BackdropLayers result = layers;
        layers = null;
        return result;
    }
    private float backdropDepth = 1f;
    private float wallpaperInset = BackdropMotion.CLOSE_INSET;
    private float backdropSpeed, insetSpeed;
    void backdrop(float depth, float inset, float depthVelocity, float insetVelocity) {
        backdropDepth = depth; wallpaperInset = inset;
        backdropSpeed = depthVelocity; insetSpeed = insetVelocity;
    }
    float backdropSpeed() { return backdropSpeed; }
    float insetSpeed() { return insetSpeed; }
    float backdropDepth() { return backdropDepth; }
    float wallpaperInset() { return wallpaperInset; }
    boolean hasMotion() { return !entries.isEmpty(); }
    void home(SurfaceControl surface, Rect bounds) {
        Parcel parcel = Parcel.obtain();
        try {
            surface.writeToParcel(parcel, 0); parcel.setDataPosition(0);
            home = SurfaceControl.CREATOR.createFromParcel(parcel); homeBounds = new Rect(bounds);
        } finally { parcel.recycle(); }
    }
    void add(int task, Rect source, SurfaceControl leash, double[] motion, Rect icon) {
        dev.ioncher.bridge.MotionSnapshot.validate(motion);
        if (entries.size() >= 8 || entries.containsKey(task)) return;
        Parcel parcel = Parcel.obtain();
        try {
            leash.writeToParcel(parcel, 0); parcel.setDataPosition(0);
            entries.put(task, new Entry(new Rect(source), SurfaceControl.CREATOR.createFromParcel(parcel), motion.clone(), new Rect(icon)));
        } finally { parcel.recycle(); }
    }
    void artwork(int task, TransitionIcon icon, ShellHomeIcons lease) {
        Entry entry = entries.get(task);
        if (entry != null) {
            entry.artwork = icon;
            if (lease != null) iconLeases.add(lease);
        }
    }
    boolean keepsHidden(String app) {
        for (ShellHomeIcons lease : iconLeases) if (lease.keepsHidden(app)) return true;
        return false;
    }
    boolean contains(int task) { return entries.containsKey(task); }
    Rect iconBounds(int task) {
        Entry entry = entries.get(task);
        return entry == null || !claimed.contains(task) ? null : new Rect(entry.icon);
    }
    TransitionIcon takeArtwork(int task, SurfaceControl parent, Rect source, double[] pose) {
        if (pose == null || parent == null || !parent.isValid()) return null;
        Entry entry = entries.get(task);
        if (!claimed.contains(task) || entry == null) return null;
        TransitionIcon result = entry.artwork;
        if (result == null || !result.layer.isValid()) return null;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.reparent(result.layer, parent).setLayer(result.layer, -1);
            result.frame(tx, bounds(pose), 1f - (float) pose[8], source.left, source.top,
                Math.min(entry.icon.width(), entry.icon.height()));
            tx.apply();
            entry.artwork = null;
            return result;
        } catch (RuntimeException ignored) { return null; }
    }
    double[] motion(int task) {
        Entry entry = entries.get(task);
        return entry == null ? null : entry.motion.clone();
    }
    double[] claim(int task, SurfaceControl surface) throws ReflectiveOperationException {
        Entry entry = entries.get(task);
        if (entry == null || !sameSurface(entry.leash, surface)) return null;
        claimed.add(task);
        return entry.motion.clone();
    }
    void restoreUnclaimed() {
        var transferred = new java.util.ArrayList<Integer>(claimed);
        for (int task : transferred) {
            Entry entry = entries.remove(task);
            if (entry != null) entry.release();
        }
        // HOME has its own normalized Recents wrapper after successful target preparation.
        if (home != null) { home.release(); home = null; homeBounds = null; }
        restore();
    }
    static RectF bounds(double[] motion) {
        return new RectF((float) motion[0], (float) motion[2], (float) motion[4], (float) motion[6]);
    }
    void applyFinal(SurfaceControl.Transaction tx) throws ReflectiveOperationException {
        var corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
        if (home != null && home.isValid()) {
            float d = backdropDepth, scale = 1f - .12f * d;
            tx.setVisibility(home, true).setScale(home, scale, scale).setAlpha(home, 1f - .18f * d)
                .setPosition(home, homeBounds.left + homeBounds.width() * (1f - scale) / 2,
                    homeBounds.top + homeBounds.height() * (1f - scale) / 2);
        }
        for (Entry entry : entries.values()) if (entry.leash.isValid()) {
            double[] pose = entry.motion;
            SurfaceFrames.apply(tx, entry.leash, entry.source, bounds(pose),
                (float) pose[8], (float) pose[12], 0, 0, corners);
            tx.setVisibility(entry.leash, true);
        }
    }
    private static boolean sameSurface(SurfaceControl a, SurfaceControl b) throws ReflectiveOperationException {
        return a.isValid() && b.isValid() && (Boolean) SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class)
            .invoke(a, b);
    }
    void target(Object change, Object info, SurfaceControl.Transaction tx, Map<?, ?> leashMap) throws Exception {
        if (incomingInfo != null && incomingInfo != info) return;
        ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo)
            change.getClass().getMethod("getTaskInfo").invoke(change);
        Entry entry = task == null ? null : entries.get(task.taskId);
        SurfaceControl original = (SurfaceControl) change.getClass().getMethod("getLeash").invoke(change);
        if (entry == null) {
            if (home != null && sameSurface(home, original)) {
                SurfaceControl parent = (SurfaceControl) leashMap.get(original);
                if (parent != null && parent.isValid()) {
                    float d = backdropDepth, scale = 1f - .12f * d;
                    float x = homeBounds.width() * (1f - scale) / 2, y = homeBounds.height() * (1f - scale) / 2;
                    // Keep the backdrop in display coordinates while only the desktop is scaled.
                    tx.setScale(parent, 1f, 1f).setPosition(parent, homeBounds.left, homeBounds.top).setAlpha(parent, 1f);
                    tx.setScale(original, scale, scale).setPosition(original, x, y).setAlpha(original, 1f - .18f * d);
                    if (layers != null) layers.seed(tx, parent, backdropDepth, wallpaperInset);
                }
            }
            return;
        }
        if (!sameSurface(entry.leash, original)) return;
        SurfaceControl parent = (SurfaceControl) leashMap.get(original);
        if (parent == null || !parent.isValid()) return;
        var corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
        Rect source = entry.source; double[] pose = entry.motion;
        tx.setScale(parent, 1f, 1f).setPosition(parent, source.left, source.top)
            .setAlpha(parent, 1f).setVisibility(parent, true);
        SurfaceFrames.apply(tx, original, source, bounds(pose), (float) pose[8], (float) pose[12],
            source.left, source.top, corners);
        if (entry.artwork != null && entry.artwork.layer.isValid()) {
            tx.reparent(entry.artwork.layer, parent).setLayer(entry.artwork.layer, -1);
            entry.artwork.frame(tx, bounds(pose), 1f - (float) pose[8], source.left, source.top,
                Math.min(entry.icon.width(), entry.icon.height()));
        }
    }
    void restore() {
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            var corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
            for (Entry entry : entries.values()) if (entry.leash.isValid()) {
                tx.setScale(entry.leash, 1f, 1f).setCrop(entry.leash, (Rect) null)
                    .setPosition(entry.leash, entry.source.left, entry.source.top).setAlpha(entry.leash, 1f);
                corners.invoke(tx, entry.leash, 0f);
            }
            if (home != null && home.isValid()) tx.setScale(home, 1f, 1f).setAlpha(home, 1f)
                .setPosition(home, homeBounds.left, homeBounds.top).setVisibility(home, false);
            tx.apply();
        } catch (ReflectiveOperationException | RuntimeException error) {
            android.util.Log.w("IoncherHook", "Gesture handoff restore failed; Shell recovery retained", error);
        } finally { clear(); }
    }
    void clear() {
        backdropDepth = 1f;
        wallpaperInset = BackdropMotion.CLOSE_INSET;
        backdropSpeed = insetSpeed = 0f;
        incomingInfo = null;
        if (layers != null) { layers.close(); layers = null; }
        for (Entry entry : entries.values()) entry.release(); entries.clear(); claimed.clear();
        for (ShellHomeIcons lease : iconLeases) lease.close();
        iconLeases.clear();
        if (home != null) { home.release(); home = null; homeBounds = null; }
    }
}
