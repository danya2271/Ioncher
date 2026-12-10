package dev.ioncher.hook;

import android.view.SurfaceControl;

/** Scale around the viewport center, not the center of a potentially wide wallpaper. */
final class WallpaperZoom {
    static final float MAX_INSET = .40f;
    static final float DEFAULT_PLATFORM_INSET = .10f;
    private WallpaperZoom() {}

    static float scale(float depth) { return 1f + MAX_INSET * depth; }
    static float position(float offset, float center, float depth) {
        return offset + (offset - center) * (MAX_INSET * depth);
    }
    static void apply(SurfaceControl.Transaction tx, SurfaceControl surface, float depth,
                      float x, float y, float centerX, float centerY) {
        float scale = scale(depth);
        tx.setScale(surface, scale, scale).setPosition(surface,
            position(x, centerX, depth), position(y, centerY, depth));
    }

    // Preserve the curve over the *whole* animation even if the fallback can only
    // zoom by 10%. Clamping the requested scale per frame would plateau at quarter depth.
    static float zoomOut(float depth, float platformInset) {
        return 1f - depth * (Math.min(MAX_INSET, platformInset) / platformInset);
    }
}
