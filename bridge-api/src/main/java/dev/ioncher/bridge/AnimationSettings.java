package dev.ioncher.bridge;

/** Bounded, immutable animation profile. Capture it at the start of a transition. */
public record AnimationSettings(int openingZoom, int closingZoom, int blur, int speed) {
    public static final int MAX_ZOOM = 40, MAX_BLUR = 100, MIN_SPEED = 80, MAX_SPEED = 140;
    public static final float MAX_INSET = MAX_ZOOM / 100f;
    public static final AnimationSettings DEFAULT = new AnimationSettings(40, 28, 100, 100);

    public AnimationSettings {
        if (openingZoom < 0 || openingZoom > MAX_ZOOM || closingZoom < 0 || closingZoom > MAX_ZOOM ||
            blur < 0 || blur > MAX_BLUR || speed < MIN_SPEED || speed > MAX_SPEED)
            throw new IllegalArgumentException("Animation setting outside its range");
    }
    public float openingInset() { return openingZoom / 100f; }
    public float closingInset() { return closingZoom / 100f; }
    public float blurOpacity() { return blur / 100f; }
    public long duration(long baseMillis) { return Math.round(baseMillis * 100.0 / speed); }
}
