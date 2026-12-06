package dev.ioncher.bridge;

/** Native direction lock and quick-switch release decision; coordinates in pixels. */
public final class NavigationGesture {
    public static final int PENDING = 0, VERTICAL = 1, HORIZONTAL = 2, REJECTED = 3;
    private final double[] state = new double[11];
    public NavigationGesture() {
        if (!NativeMotion.available()) throw new IllegalStateException("Native navigation unavailable");
    }
    public void begin(float x, float y, long time, float width, float slop) {
        beginNative(state, x, y, time, width, slop);
    }
    public int move(float x, float y, long time) { return updateNative(state, x, y, time, false, false); }
    public int end(float x, float y, long time, boolean cancelled) {
        return updateNative(state, x, y, time, true, cancelled);
    }
    private static native void beginNative(double[] state, float x, float y, long time, float width, float slop);
    private static native int updateNative(double[] state, float x, float y, long time, boolean end, boolean cancel);
}
