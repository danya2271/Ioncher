package dev.ioncher.hook;

/** Positive depth enlarges the wallpaper by half the old 8.5% inset. */
final class WallpaperZoom {
    static final float OLD_MAX_INSET = .085f;
    private WallpaperZoom() {}
    static float inset(float depth) { return OLD_MAX_INSET / 2 * depth; }

    // 1 is scale 1, 0 is config_wallpaperMaxScale. Match the disposable wrapper's
    // increase rather than layering a different, device-dependent zoom on top of it.
    static float zoomOut(float depth, float platformInset) {
        return Math.max(0f, 1f - inset(depth) / platformInset);
    }
}
