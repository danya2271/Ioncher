package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Display;
import android.view.SurfaceControl;
import java.lang.reflect.Method;

/** One detached compositor mirror, prepared off Shell and borrowed by at most one motion owner. */
final class WallpaperMirror {
    interface Source { SurfaceControl create() throws ReflectiveOperationException; }
    private final Handler worker;
    private final Source source;
    private SurfaceControl idle;
    private boolean enabled, warming, borrowed, unsupported;
    private long generation, nextAttempt;
    private int retryMillis = 250;

    WallpaperMirror(Context context, Handler worker) { this(worker, new WindowManagerSource(context)); }
    WallpaperMirror(Handler worker, Source source) { this.worker = worker; this.source = source; }

    synchronized void enabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        invalidate();
    }
    synchronized void invalidate() {
        generation++;
        nextAttempt = 0;
        retryMillis = 250;
        if (idle != null) { idle.release(); idle = null; }
        warm();
    }
    synchronized void warm() {
        if (!enabled || warming || borrowed || idle != null || unsupported) return;
        long now = SystemClock.uptimeMillis();
        if (now < nextAttempt) return;
        nextAttempt = now + retryMillis;
        long request = generation;
        warming = worker.post(() -> prepare(request));
    }
    private void prepare(long request) {
        SurfaceControl ready = null;
        boolean missingContract = false;
        try { if (current(request)) ready = source.create(); }
        catch (ClassNotFoundException | NoSuchMethodException missing) { missingContract = true; }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // A missing/hidden wallpaper or a denied platform call is cosmetic.
        }
        synchronized (this) {
            warming = false;
            unsupported |= missingContract;
            if (current(request) && ready != null && ready.isValid()) {
                idle = ready;
                retryMillis = 250;
            } else {
                if (ready != null) ready.release();
                if (request == generation) {
                    retryMillis = Math.min(4_000, retryMillis * 2);
                    nextAttempt = SystemClock.uptimeMillis() + retryMillis;
                }
            }
            if (request != generation) warm();
        }
    }
    synchronized Lease acquire() {
        if (!enabled || borrowed || idle == null) { warm(); return null; }
        SurfaceControl surface = idle;
        idle = null;
        if (!surface.isValid()) { surface.release(); warm(); return null; }
        borrowed = true;
        return new Lease(surface, generation);
    }
    private synchronized boolean current(long version) { return enabled && version == generation; }
    private synchronized void returned(SurfaceControl surface, long version, boolean detached) {
        borrowed = false;
        if (detached && current(version) && surface.isValid()) idle = surface;
        else { surface.release(); nextAttempt = 0; }
        warm();
    }

    final class Lease implements AutoCloseable {
        private final SurfaceControl surface;
        private final long version;
        private boolean closed;
        Lease(SurfaceControl surface, long version) { this.surface = surface; this.version = version; }
        boolean attach(SurfaceControl.Transaction tx, SurfaceControl parent, int layer, Rect viewport, float depth) {
            if (!parent.isValid() || viewport.isEmpty() || !available()) return false;
            try {
                tx.reparent(surface, parent).setLayer(surface, layer);
                return frame(tx, viewport, depth);
            } catch (RuntimeException ignored) { return false; }
        }
        boolean frame(SurfaceControl.Transaction tx, Rect viewport, float depth) {
            if (!available()) { hide(tx); return false; }
            try {
                WallpaperZoom.apply(tx, surface, depth, 0, 0, viewport.exactCenterX(), viewport.exactCenterY());
                tx.setVisibility(surface, depth > 0f);
                return true;
            } catch (RuntimeException ignored) { hide(tx); return false; }
        }
        void hide(SurfaceControl.Transaction tx) {
            if (!closed && surface.isValid()) try { tx.setVisibility(surface, false); }
            catch (RuntimeException ignored) { /* The parent may already be gone. */ }
        }
        private boolean available() { return !closed && current(version) && surface.isValid(); }
        @Override public void close() {
            if (closed) return;
            closed = true;
            boolean detached = false;
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                if (surface.isValid()) {
                    tx.setVisibility(surface, false).reparent(surface, null).apply();
                    detached = true;
                }
            } catch (RuntimeException ignored) { /* Shell's parent cleanup also removes its subtree. */ }
            finally { returned(surface, version, detached); }
        }
    }

    /** WM already supports mirroring the visible wallpaper, independent of its engine/UID. */
    private static final class WindowManagerSource implements Source {
        private final Context context;
        private Object windowManager;
        private Method mirror, currentUser;
        WindowManagerSource(Context context) { this.context = context; }
        @Override public SurfaceControl create() throws ReflectiveOperationException {
            var keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked()) return null;
            if (currentUser == null) currentUser = ActivityManager.class.getMethod("getCurrentUser");
            if ((Integer) currentUser.invoke(null) != 0) return null;
            if (mirror == null) {
                var global = Class.forName("android.view.WindowManagerGlobal");
                windowManager = global.getMethod("getWindowManagerService").invoke(null);
                mirror = Class.forName("android.view.IWindowManager").getMethod("mirrorWallpaperSurface", int.class);
            }
            return (SurfaceControl) mirror.invoke(windowManager, Display.DEFAULT_DISPLAY);
        }
    }
}
