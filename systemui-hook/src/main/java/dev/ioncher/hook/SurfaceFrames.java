package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.SurfaceControl;
import java.lang.reflect.Method;
import dev.ioncher.bridge.Protocol;

/** Only coordinates are accepted over Binder; every affected layer is owned by this session. */
final class SurfaceFrames {
    private SurfaceFrames() {}
    static void validate(RectF bounds, float alpha, float depth, float radius) {
        if (bounds == null || !Float.isFinite(bounds.left) || !Float.isFinite(bounds.top) ||
            !Float.isFinite(bounds.right) || !Float.isFinite(bounds.bottom) ||
            bounds.left < -32768 || bounds.top < -32768 ||
            bounds.right > 32768 || bounds.bottom > 32768 ||
            bounds.width() < 1 || bounds.height() < 1 ||
            bounds.width() > 32768 || bounds.height() > 32768 ||
            !Float.isFinite(alpha) || alpha < 0 || alpha > 1 ||
            !Float.isFinite(depth) || depth < 0 || depth > 1 ||
            !Float.isFinite(radius) || radius < 0 || radius > 4096)
            throw new IllegalArgumentException("Invalid surface frame");
    }
    static void validateOverview(int destination, float travel, float blend) {
        if (!Float.isFinite(travel) || travel < 0f || travel > 1f ||
            !Float.isFinite(blend) || blend < 0f || blend > 1f ||
            (destination != Protocol.GESTURE_RECENTS && (travel != 0f || blend != 0f)) ||
            (blend > 0f && travel != 1f))
            throw new IllegalArgumentException("Invalid overview frame phase");
    }
    static void apply(SurfaceControl.Transaction tx, SurfaceControl layer, Rect source,
                      RectF frame, float alpha, float radius, int originX, int originY,
                      Method corners) throws ReflectiveOperationException {
        float scale = Math.max(frame.width() / source.width(), frame.height() / source.height());
        int w = Math.min(source.width(), Math.round(frame.width() / scale));
        int h = Math.min(source.height(), Math.round(frame.height() / scale));
        int x = (source.width() - w) / 2, y = (source.height() - h) / 2;
        tx.setScale(layer, scale, scale)
            .setPosition(layer, frame.left - x * scale - originX,
                frame.top - y * scale - originY)
            .setCrop(layer, new Rect(x, y, x + w, y + h)).setAlpha(layer, alpha);
        corners.invoke(tx, layer, radius / scale);
    }
}
