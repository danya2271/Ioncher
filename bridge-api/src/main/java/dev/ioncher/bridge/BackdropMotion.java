package dev.ioncher.bridge;

/** Shared backdrop endpoints, drag blends and autonomous fade. */
public final class BackdropMotion {
    public static final float OPEN_INSET = AnimationSettings.DEFAULT.openingInset();
    public static final float CLOSE_INSET = AnimationSettings.DEFAULT.closingInset();
    private BackdropMotion() {}

    /** Fast start, progressively slower finish with zero speed at the endpoint. */
    public static float fade(double progress) {
        return NativeMotion.quadratic((float) Math.max(0, Math.min(1, progress)));
    }

    /** Derivative of fade with respect to normalized time; use the same clock for reversals. */
    public static double fadeSlope(double progress) {
        return 2 * (1 - Math.max(0, Math.min(1, progress)));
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
