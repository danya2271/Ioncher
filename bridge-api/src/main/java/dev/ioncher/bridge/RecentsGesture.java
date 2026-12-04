package dev.ioncher.bridge;

/** Single-pointer gesture policy. Coordinates are pixels, times are monotonic milliseconds. */
public final class RecentsGesture {
    // Value-state layout shared by JNI and the Java fallback; never a native pointer.
    private final double[] state = new double[15];

    public void begin(float x, float y, long time, float displayHeight, float touchSlop) {
        NativeMotion.gestureBegin(state, x, y, time, displayHeight, touchSlop);
    }
    public void move(float x, float y, long time) {
        if (state[10] == 0 || !Float.isFinite(x) || !Float.isFinite(y) || time < state[6]) return;
        NativeMotion.gestureMove(state, x, y, time);
    }
    public float progress() {
        return (float) state[12];
    }
    public boolean shouldCapture() { return state[10] == 1 && state[11] == 1; }
    /** Progress units/second; zero after a real pause, bounded across input stalls. */
    public float velocity() { return (float) state[13]; }
    public float horizontal() { return (float) state[14]; }
    public int end(float x, float y, long time, boolean cancelled) {
        return NativeMotion.gestureEnd(state, x, y, time, cancelled);
    }
}
