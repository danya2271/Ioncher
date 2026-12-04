package dev.ioncher.hook;

import android.app.WallpaperManager;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.view.View;
import java.lang.reflect.Method;

/** Use a window in SystemUI's own WindowSession; never forward the launcher's window token. */
final class WallpaperDepth {
    private final Context context;
    private final Handler main, worker;
    private Method zoom, views;
    private Object global;
    private float pending;
    private boolean queued;
    private boolean unavailable;
    private volatile IBinder token;
    private boolean resolving;
    WallpaperDepth(Context context, Handler main, Handler worker) {
        this.context = context; this.main = main; this.worker = worker;
    }
    synchronized void frame(float depth) {
        if (unavailable) return;
        pending = Math.max(0f, Math.min(1f, depth));
        if (queued) return;
        queued = true;
        worker.post(() -> {
            float value;
            synchronized (this) { queued = false; value = pending; }
            try {
                if (token == null) {
                    resolveToken();
                    return;
                }
                if (zoom == null) zoom = WallpaperManager.class.getMethod("setWallpaperZoomOut", IBinder.class, float.class);
                zoom.invoke(context.getSystemService(WallpaperManager.class), token, value);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Cosmetic fallback only: never cancel or claim a transition for wallpaper zoom.
                synchronized (this) { unavailable = true; }
            }
        });
    }
    private synchronized void resolveToken() {
        if (resolving) return;
        resolving = true;
        main.post(() -> {
            try {
                if (views == null) {
                    Class<?> type = Class.forName("android.view.WindowManagerGlobal");
                    global = type.getMethod("getInstance").invoke(null);
                    views = type.getMethod("getWindowViews");
                }
                for (Object root : (java.util.List<?>) views.invoke(global)) {
                    if (root instanceof View view && view.isAttachedToWindow() && view.getWindowToken() != null) {
                        token = view.getWindowToken();
                        break;
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                synchronized (this) { unavailable = true; }
            } finally {
                float value;
                synchronized (this) { resolving = false; value = pending; }
                if (token != null) frame(value);
            }
        });
    }
}
