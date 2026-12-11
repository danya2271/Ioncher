package dev.ioncher.hook;

import android.view.SurfaceControl;
import dev.ioncher.bridge.AnimationSettings;

/** Scale around the viewport center, not the center of a potentially wide wallpaper. */
final class WallpaperZoom {
    static final float DEFAULT_PLATFORM_INSET = .10f;
    private WallpaperZoom() {}

    static float scale(float inset) { return 1f + inset; }
    static float position(float offset, float center, float inset) {
        return offset + (offset - center) * inset;
    }
    static void apply(SurfaceControl.Transaction tx, SurfaceControl surface, float inset,
                      float x, float y, float centerX, float centerY) {
        float scale = scale(inset);
        tx.setScale(surface, scale, scale).setPosition(surface,
            position(x, centerX, inset), position(y, centerY, inset));
    }

    static float overviewInset(float releasedInset, float travel) {
        return releasedInset * (1f - travel);
    }

    // Preserve the curve over the *whole* animation even if the fallback can only
    // zoom by 10%. Clamping the requested scale per frame would plateau at quarter depth.
    static float zoomOut(float inset, float platformInset) {
        return 1f - (inset / AnimationSettings.MAX_INSET) *
            (Math.min(AnimationSettings.MAX_INSET, platformInset) / platformInset);
    }
}
