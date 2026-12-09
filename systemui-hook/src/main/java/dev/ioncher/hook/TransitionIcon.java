package dev.ioncher.hook;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Paint;
import android.view.Surface;
import android.view.SurfaceControl;

/** Session-local exact artwork below the fading app. No dependency on an occluded HOME ViewRoot. */
final class TransitionIcon {
    private static final int SIZE = 192;
    final SurfaceControl layer;
    private TransitionIcon(SurfaceControl layer) { this.layer = layer; }

    static TransitionIcon create(Bitmap artwork, SurfaceControl parent) throws Exception {
        // No package-icon approximation: a missing exact HOME image keeps app content visible.
        if (artwork==null || artwork.isRecycled()) return null;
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
                canvas.drawBitmap(artwork,null,new android.graphics.Rect(0,0,SIZE,SIZE),
                    new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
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
        float size = Float.isFinite(targetSize) ?
            dev.ioncher.bridge.IconMorph.iconScale(frameSize,targetSize) : frameSize;
        // Artwork is below app content. An opaque backing plus fading source-over app
        // gives complementary visible weights, without the 25% opacity dip of two fades.
        alpha = alpha > 0f ? 1f : 0f;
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
