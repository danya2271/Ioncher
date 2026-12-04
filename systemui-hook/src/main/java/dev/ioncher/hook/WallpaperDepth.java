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
    private final Handler main;
    private Method zoom, views;
    private Object global;
    private float pending;
    private boolean queued;
    private boolean unavailable;
    WallpaperDepth(Context context, Handler main) { this.context = context; this.main = main; }
    synchronized void frame(float depth) {
        if (unavailable) return;
        pending = Math.max(0f, Math.min(1f, depth));
        if (queued) return;
        queued = true;
        main.post(() -> {
            float value;
            synchronized (this) { queued = false; value = pending; }
            try {
                if (zoom == null) {
                    zoom = WallpaperManager.class.getMethod("setWallpaperZoomOut", IBinder.class, float.class);
                    Class<?> type = Class.forName("android.view.WindowManagerGlobal");
                    global = type.getMethod("getInstance").invoke(null);
                    views = type.getMethod("getWindowViews");
                }
                // All roots returned by this process-local singleton belong to SystemUI.
                for (Object root : (java.util.List<?>) views.invoke(global)) {
                    if (root instanceof View view && view.isAttachedToWindow() &&
                        view.getWindowToken() != null) {
                        zoom.invoke(context.getSystemService(WallpaperManager.class), view.getWindowToken(), value);
                        return;
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Cosmetic fallback only: never cancel or claim a transition for wallpaper zoom.
                synchronized (this) { unavailable = true; }
            }
        });
    }
}
