package dev.ioncher.bridge;

/** Bounds and ordering for the input-only Binder protocol (MotionEvent action values). */
public final class GestureInput {
    private long lastTime;
    private boolean ended;

    public static void validate(float x, float y, long time, long now) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || x < -16384 || x > 16384 ||
            y < -16384 || y > 16384 || time < 1 || time > now + 20 || now - time > 1000)
            throw new IllegalArgumentException("Invalid gesture input");
    }
    public GestureInput(long downTime) {
        if (downTime < 1) throw new IllegalArgumentException("Invalid down time");
        lastTime = downTime;
    }
    public boolean accept(int action, long time) {
        if (ended || time < lastTime || (action != 1 && action != 2 && action != 3))
            return false;
        lastTime = time;
        ended = action == 1 || action == 3;
        return true;
    }
}
