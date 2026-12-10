package dev.ioncher.hook;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.os.IBinder;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import java.lang.reflect.Method;
import dev.ioncher.bridge.AnimationSettings;

/** Best-effort zoom on this process's WindowSession, coalesced off the Shell thread. */
final class WallpaperDepth {
    // Do not overwrite the notification shade's independent zoom request.
    private static final int STATUS_BAR = 2000, NAVIGATION_BAR = 2019;
    private final Context context;
    private final Handler main, worker;
    private final float platformInset;
    private Method zoom, views;
    private Object global;
    private float pending, applied = Float.NaN;
    private boolean enabled, queued, unavailable, resolving;
    private IBinder token;

    WallpaperDepth(Context context, Handler main, Handler worker) {
        this.context = context; this.main = main; this.worker = worker;
        platformInset = platformInset(context.getResources());
    }
    private static float platformInset(Resources resources) {
        int id = resources.getIdentifier("config_wallpaperMaxScale", "dimen", "android");
        if (id != 0) try {
            float scale = resources.getFloat(id);
            if (Float.isFinite(scale) && scale > 1f) return scale - 1f;
        } catch (Resources.NotFoundException ignored) { /* OEM resource may not be a float. */ }
        return WallpaperZoom.DEFAULT_PLATFORM_INSET;
    }
    synchronized void enabled(boolean value) {
        if (enabled == value) {
            if (value && token == null) schedule();
            return;
        }
        enabled = value;
        // AOSP's platform default request (0) is neutral to other windows' max
        // zoom-out calculation. Only an eligible Ioncher HOME opts into 1 as its baseline.
        pending = value ? 1f : 0f;
        schedule();
    }
    synchronized void frame(float inset) {
        if (!enabled || !Float.isFinite(inset)) return;
        pending = WallpaperZoom.zoomOut(Math.max(0f, Math.min(AnimationSettings.MAX_INSET, inset)), platformInset);
        schedule();
    }
    private synchronized void schedule() {
        if (queued || unavailable || (!enabled && token == null)) return;
        if (pending == applied && token != null) return;
        queued = worker.post(this::apply);
    }
    private void apply() {
        float value;
        IBinder window;
        synchronized (this) {
            queued = false;
            if (unavailable) return;
            value = pending;
            window = token;
            if (window == null) {
                if (enabled) resolveToken();
                return;
            }
            if (value == applied) return;
        }
        try {
            if (zoom == null) zoom = WallpaperManager.class.getMethod("setWallpaperZoomOut", IBinder.class, float.class);
            zoom.invoke(context.getSystemService(WallpaperManager.class), window, value);
            synchronized (this) {
                if (window == token) applied = value;
                // An in-flight write can have superseded the old applied value, even if
                // a newer frame requested that same old value while Binder was busy.
                if (pending != applied) schedule();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Unsupported OEM layouts/wallpapers must not affect transition ownership.
            synchronized (this) { unavailable = true; }
        }
    }
    private synchronized void resolveToken() {
        if (resolving) return;
        resolving = main.post(() -> {
            try {
                if (views == null) {
                    Class<?> type = Class.forName("android.view.WindowManagerGlobal");
                    global = type.getMethod("getInstance").invoke(null);
                    views = type.getMethod("getWindowViews");
                }
                for (Object root : (java.util.List<?>) views.invoke(global)) {
                    if (!(root instanceof View view) || !view.isAttachedToWindow() || view.getDisplay() == null ||
                        view.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY ||
                        !(view.getLayoutParams() instanceof WindowManager.LayoutParams params) ||
                        (params.type != STATUS_BAR && params.type != NAVIGATION_BAR) || view.getWindowToken() == null)
                        continue;
                    synchronized (this) { applied = Float.NaN; token = view.getWindowToken(); }
                    view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        @Override public void onViewAttachedToWindow(View attached) {}
                        @Override public void onViewDetachedFromWindow(View detached) {
                            detached.removeOnAttachStateChangeListener(this);
                            synchronized (WallpaperDepth.this) {
                                token = null; applied = Float.NaN;
                                schedule();
                            }
                        }
                    });
                    break;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                synchronized (this) { unavailable = true; }
            } finally {
                synchronized (this) {
                    resolving = false;
                    if (token != null) schedule();
                }
            }
        });
    }
}
