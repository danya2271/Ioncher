package dev.ioncher.hook;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Surface;
import android.view.SurfaceControl;

/** Session-local artwork above the app. No dependency on an occluded HOME ViewRoot. */
final class TransitionIcon {
    private static final int SIZE = 192;
    final SurfaceControl layer;
    private TransitionIcon(SurfaceControl layer) { this.layer = layer; }

    static TransitionIcon create(Context context, String app, SurfaceControl parent) throws Exception {
        Drawable drawable = context.getPackageManager().getApplicationIcon(app);
        Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
        Object b = builder.getConstructor().newInstance();
        builder.getMethod("setName", String.class).invoke(b, "Ioncher transition icon");
        builder.getMethod("setParent", SurfaceControl.class).invoke(b, parent);
        builder.getMethod("setHidden", boolean.class).invoke(b, true);
        builder.getMethod("setBufferSize", int.class, int.class).invoke(b, SIZE, SIZE);
        builder.getMethod("setFormat", int.class).invoke(b, PixelFormat.TRANSLUCENT);
        SurfaceControl layer = (SurfaceControl) builder.getMethod("build").invoke(b);
        Surface surface = null;
        try {
            surface = Surface.class.getConstructor(SurfaceControl.class).newInstance(layer);
            Canvas canvas = surface.lockCanvas(null);
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                int w = drawable.getIntrinsicWidth(), h = drawable.getIntrinsicHeight();
                if (w <= 0 || h <= 0) { w = SIZE; h = SIZE; }
                float scale = Math.min((float) SIZE / w, (float) SIZE / h);
                int width = Math.round(w * scale), height = Math.round(h * scale);
                drawable.setBounds((SIZE - width) / 2, (SIZE - height) / 2,
                    (SIZE + width) / 2, (SIZE + height) / 2);
                drawable.draw(canvas);
            } finally { surface.unlockCanvasAndPost(canvas); }
            return new TransitionIcon(layer);
        } catch (Throwable failure) {
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                SurfaceControlMethods.transaction("remove", SurfaceControl.class).invoke(tx, layer);
                tx.apply();
            } finally { layer.release(); }
            throw failure;
        } finally { if (surface != null) surface.release(); }
    }
    void frame(SurfaceControl.Transaction tx, RectF bounds, float alpha, int originX, int originY) {
        frame(tx, bounds, alpha, originX, originY, Float.POSITIVE_INFINITY);
    }
    void frame(SurfaceControl.Transaction tx, RectF bounds, float alpha, int originX, int originY,
               float targetSize) {
        float frameSize = Math.min(bounds.width(), bounds.height());
        float size = Math.min(frameSize, targetSize * 1.12f);
        float remaining = Float.isFinite(targetSize) ? Math.max(0f, Math.min(1f,
            (frameSize / Math.max(1f, targetSize) - 1f) / 1.5f)) : 0f;
        alpha *= 1f - remaining * remaining * (3f - 2f * remaining);
        tx.setScale(layer, size / SIZE, size / SIZE)
            .setPosition(layer, bounds.centerX() - size / 2 - originX,
                bounds.centerY() - size / 2 - originY)
            .setAlpha(layer, alpha).setVisibility(layer, true);
    }
    void remove(SurfaceControl.Transaction tx) throws ReflectiveOperationException {
        if (layer.isValid()) SurfaceControlMethods.transaction("remove", SurfaceControl.class)
            .invoke(tx, layer);
    }
}
