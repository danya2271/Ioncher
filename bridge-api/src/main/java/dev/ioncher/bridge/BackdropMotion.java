package dev.ioncher.bridge;

/** A full-duration backdrop sample, independent of the window's geometry or spring. */
public final class BackdropMotion {
    private BackdropMotion() {}

    public static float sample(float from, float to, double seconds, long durationMillis) {
        return blend(from, to, seconds * 1000 / durationMillis);
    }

    public static float blend(float from, float to, double progress) {
        if (progress <= 0) return from;
        if (progress >= 1) return to;
        return from + (to - from) * NativeMotion.reveal((float) progress, 0, 1);
    }
}
