package dev.ioncher.hook;

import android.app.ActivityManager;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Parcel;
import android.view.SurfaceControl;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shell-confined, short-lived pose transfer. Surface capabilities never leave SystemUI. */
final class GestureHandoff {
    private record Entry(Rect source, SurfaceControl leash, double[] motion) {}
    private final Map<Integer, Entry> entries = new LinkedHashMap<>();
    private final java.util.Set<Integer> claimed = new java.util.HashSet<>();
    private SurfaceControl home;
    private Rect homeBounds;
    private final GestureBackdrop backdrop = new GestureBackdrop();
    void backdrop(GestureBackdrop value) { backdrop.inherit(value); }
    void inheritBackdrop(GestureBackdrop target) { target.inherit(backdrop); }
    boolean hasMotion() { return !entries.isEmpty(); }
    void home(SurfaceControl surface, Rect bounds) {
        Parcel parcel = Parcel.obtain();
        try {
            surface.writeToParcel(parcel, 0); parcel.setDataPosition(0);
            home = SurfaceControl.CREATOR.createFromParcel(parcel); homeBounds = new Rect(bounds);
        } finally { parcel.recycle(); }
    }
    void add(int task, Rect source, SurfaceControl leash, double[] motion) {
        dev.ioncher.bridge.MotionSnapshot.validate(motion);
        if (entries.size() >= 8 || entries.containsKey(task)) return;
        Parcel parcel = Parcel.obtain();
        try {
            leash.writeToParcel(parcel, 0); parcel.setDataPosition(0);
            entries.put(task, new Entry(new Rect(source), SurfaceControl.CREATOR.createFromParcel(parcel), motion.clone()));
        } finally { parcel.recycle(); }
    }
    double[] motion(int task) {
        Entry entry = entries.get(task);
        return entry == null ? null : entry.motion().clone();
    }
    double[] claim(int task, SurfaceControl surface) throws ReflectiveOperationException {
        Entry entry = entries.get(task);
        if (entry == null || !(Boolean) SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class)
                .invoke(entry.leash(), surface)) return null;
        claimed.add(task);
        return entry.motion().clone();
    }
    void restoreUnclaimed() {
        var transferred = new java.util.ArrayList<Integer>(claimed);
        for (int task : transferred) {
            Entry entry = entries.remove(task);
            if (entry != null) entry.leash().release();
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
            float d = depth(), scale = 1f - .12f * d;
            tx.setVisibility(home, true).setScale(home, scale, scale).setAlpha(home, 1f - .18f * d)
                .setPosition(home, homeBounds.left + homeBounds.width() * (1f - scale) / 2,
                    homeBounds.top + homeBounds.height() * (1f - scale) / 2);
        }
        for (Entry entry : entries.values()) if (entry.leash().isValid()) {
            double[] pose = entry.motion();
            SurfaceFrames.apply(tx, entry.leash(), entry.source(), bounds(pose),
                (float) pose[8], (float) pose[12], 0, 0, corners);
            tx.setVisibility(entry.leash(), true);
        }
    }
    float depth() { return entries.isEmpty() ? 0f : (float) entries.values().iterator().next().motion()[10]; }
    void target(Object change, SurfaceControl.Transaction tx, Map<?, ?> leashMap) throws Exception {
        ActivityManager.RunningTaskInfo task = (ActivityManager.RunningTaskInfo)
            change.getClass().getMethod("getTaskInfo").invoke(change);
        Entry entry = task == null ? null : entries.get(task.taskId);
        SurfaceControl original = (SurfaceControl) change.getClass().getMethod("getLeash").invoke(change);
        if (entry == null) {
            if (home != null && (Boolean) SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class)
                    .invoke(home, original)) {
                SurfaceControl parent = (SurfaceControl) leashMap.get(original);
                if (parent != null && parent.isValid()) {
                    float d = depth(), scale = 1f - .12f * d;
                    tx.setScale(original, 1f, 1f).setPosition(original, 0, 0).setAlpha(original, 1f);
                    tx.setScale(parent, scale, scale).setAlpha(parent, 1f - .18f * d)
                        .setPosition(parent, homeBounds.left + homeBounds.width() * (1f - scale) / 2,
                            homeBounds.top + homeBounds.height() * (1f - scale) / 2);
                }
            }
            return;
        }
        if (!(Boolean) SurfaceControl.class.getMethod("isSameSurface", SurfaceControl.class)
                .invoke(entry.leash(), original)) return;
        SurfaceControl parent = (SurfaceControl) leashMap.get(original);
        if (parent == null || !parent.isValid()) return;
        var corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
        tx.setScale(original, 1f, 1f).setCrop(original, (Rect) null).setAlpha(original, 1f);
        corners.invoke(tx, original, 0f);
        Rect source = entry.source(); double[] pose = entry.motion();
        SurfaceFrames.apply(tx, parent, source, bounds(pose), (float) pose[8], (float) pose[12], 0, 0, corners);
    }
    void restore() {
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            var corners = SurfaceControlMethods.transaction("setCornerRadius", SurfaceControl.class, float.class);
            for (Entry entry : entries.values()) if (entry.leash().isValid()) {
                tx.setScale(entry.leash(), 1f, 1f).setCrop(entry.leash(), (Rect) null)
                    .setPosition(entry.leash(), entry.source().left, entry.source().top).setAlpha(entry.leash(), 1f);
                corners.invoke(tx, entry.leash(), 0f);
            }
            if (home != null && home.isValid()) tx.setScale(home, 1f, 1f).setAlpha(home, 1f)
                .setPosition(home, homeBounds.left, homeBounds.top).setVisibility(home, false);
            tx.apply();
        } catch (ReflectiveOperationException | RuntimeException error) {
            android.util.Log.w("IoncherHook", "Gesture handoff restore failed; Shell recovery retained", error);
        } finally { clear(); }
    }
    void clear() {
        backdrop.clear();
        for (Entry entry : entries.values()) entry.leash().release(); entries.clear(); claimed.clear();
        if (home != null) { home.release(); home = null; homeBounds = null; }
    }
}
