package dev.ioncher.bridge;

/** Size-driven app/artwork blend and screen-space corners, sampled by the C++ backend. */
public final class IconMorph {
    public static final float ICON_RADIUS_FRACTION = .22f;
    private final double[] spec, sample = new double[2];
    private double sampledSize;
    public IconMorph(double full, double icon, double from, boolean opening, double alpha, double radius) {
        spec = new double[]{full, icon, from, opening ? 1 : 0, alpha, radius};
        NativeMotion.iconMorph(spec, from, sample);
        sampledSize = from;
    }
    private void sample(double size) {
        if (size == sampledSize) return;
        NativeMotion.iconMorph(spec, size, sample);
        sampledSize = size;
    }
    public float alpha(double size) { sample(size); return (float) sample[0]; }
    public float radius(double size) { sample(size); return (float) sample[1]; }
    public static float iconScale(float frameSize, float targetSize) {
        return Math.max(0, Math.min(frameSize, targetSize * 2.4f));
    }
}
