package dev.ioncher.bridge;

/** Shared backdrop endpoints and full-duration, cubic opacity/zoom sampling. */
public final class BackdropMotion {
    public static final float OPEN_INSET = .40f, CLOSE_INSET = .28f;
    private BackdropMotion() {}

    public static float sample(float from, float to, double seconds, long durationMillis) {
        return blend(from, to, seconds * 1000 / durationMillis);
    }

    public static float blend(float from, float to, double progress) {
        return interpolate(from, to, ease(progress));
    }

    public static float ease(double progress) {
        if (progress <= 0) return 0f;
        if (progress >= 1) return 1f;
        return NativeMotion.reveal((float) progress, 0, 1);
    }

    public static float interpolate(float from, float to, float eased) {
        if (eased == 0) return from;
        if (eased == 1) return to;
        return from + (to - from) * eased;
    }
}
