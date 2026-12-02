package dev.ioncher.bridge;

/** Single-pointer gesture policy. Coordinates are pixels, times are monotonic milliseconds. */
public final class RecentsGesture {
    private float startX, startY, previousY, displacement, velocity;
    private long previousTime, lastMotion;
    private float height, slop;
    private boolean down, dragging;

    public void begin(float x, float y, long time, float displayHeight, float touchSlop) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || displayHeight <= 0 || touchSlop <= 0)
            throw new IllegalArgumentException("Invalid gesture geometry");
        startX = x; startY = previousY = y;
        previousTime = lastMotion = time;
        height = displayHeight; slop = touchSlop;
        displacement = velocity = 0;
        down = true; dragging = false;
    }
    public void move(float x, float y, long time) {
        if (!down || !Float.isFinite(x) || !Float.isFinite(y) || time < previousTime) return;
        displacement = startY - y;
        long dt = time - previousTime;
        if (dt > 0) {
            float sample = (previousY - y) * 1000f / dt / height;
            float weight = 1f - (float) Math.exp(-dt / 24f);
            velocity += (sample - velocity) * weight;
        }
        if (Math.abs(previousY - y) > slop * .08f) lastMotion = time;
        previousY = y; previousTime = time;
        if (!dragging && displacement > slop && displacement > Math.abs(x - startX) * 1.3f)
            dragging = true;
    }
    public float progress() {
        return Math.max(0f, Math.min(1f, (displacement - slop) / (height * .55f)));
    }
    public boolean shouldCapture() { return down && dragging; }
    public int end(float x, float y, long time, boolean cancelled) {
        if (!down) return Protocol.GESTURE_CANCEL;
        move(x, y, time);
        down = false;
        if (cancelled || !dragging || progress() < .04f || velocity < -.35f)
            return Protocol.GESTURE_CANCEL;
        // Pause is measured from actual movement, not the total duration of the swipe.
        if (time - lastMotion >= 140 && progress() >= .12f) return Protocol.GESTURE_RECENTS;
        if (progress() >= .16f || velocity > .45f) return Protocol.GESTURE_HOME;
        return Protocol.GESTURE_CANCEL;
    }
}
