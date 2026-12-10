package dev.ioncher.bridge;

/** Shared cubic window pose. Android clocks, handles and transactions stay outside. */
public final class WindowTrajectory {
    public static final long CLOSE_MILLIS = 260, OPEN_MILLIS = 380;
    private final double[] state = new double[24], initial;
    private final double duration;
    private final IconMorph morph;
    private final MotionOverlap overlap;
    private double elapsed;

    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot) {
        this(source, icon, opening, snapshot, opening ? 0f : BackdropMotion.CLOSE_INSET);
    }

    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot, float wallpaperInset) {
        this(source, icon, opening, snapshot, wallpaperInset, 0f, false);
    }

    /** Retarget a visible window while maintaining its momentum during the short overlap. */
    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot, float wallpaperInset,
                            float wallpaperSpeed, boolean continuing) {
        rect(source); rect(icon);
        if (!Float.isFinite(wallpaperInset) || wallpaperInset < 0 || wallpaperInset > BackdropMotion.OPEN_INSET)
            throw new IllegalArgumentException("Invalid wallpaper inset");
        duration = (opening ? OPEN_MILLIS : CLOSE_MILLIS) / 1000.0;
        float[] from = opening ? icon : source, to = opening ? source : icon;
        double iconRadius = Math.min(icon[2] - icon[0], icon[3] - icon[1]) * IconMorph.ICON_RADIUS_FRACTION;
        for (int i = 0; i < 4; i++) {
            state[i * 3] = from[i];
            state[i * 3 + 2] = to[i];
        }
        state[12] = state[15] = opening ? 0 : 1;
        state[14] = state[17] = opening ? 1 : 0;
        state[18] = opening ? iconRadius : 0;
        state[20] = opening ? 0 : iconRadius;
        state[21] = wallpaperInset;
        state[23] = opening ? BackdropMotion.OPEN_INSET : 0;
        if (snapshot != null) {
            MotionSnapshot.validate(snapshot);
            for (int i = 0; i < 7; i++) state[i * 3] = snapshot[i * 2];
            // Only geometry carries momentum. Opacity and zoom ease independently;
            // alpha and radius are still driven by the size morph.
            for (int i = 0; i < 4; i++) state[i * 3 + 1] = snapshot[i * 2 + 1];
        }
        morph = new IconMorph(Math.min(source[2] - source[0], source[3] - source[1]),
            Math.min(icon[2] - icon[0], icon[3] - icon[1]), size(), opening, state[12], state[18]);
        if (continuing && snapshot != null) {
            state[16] = snapshot[11];
            state[22] = wallpaperSpeed;
            overlap = MotionOverlap.window(state, true);
            // The new backdrop clock starts from rest; the old momentum is blended over it.
            state[16] = state[22] = 0;
        } else overlap = null;
        MotionSnapshot.limitWindowVelocity(state, duration);
        initial = state.clone();
        if (overlap != null) advanceTo(0);
    }

    private static void rect(float[] r) {
        if (r == null || r.length != 4) throw new IllegalArgumentException("Rectangle required");
        for (float v : r) if (!Float.isFinite(v) || Math.abs(v) > 32768)
            throw new IllegalArgumentException("Invalid rectangle");
        if (r[2] - r[0] < 1 || r[3] - r[1] < 1 || r[2] - r[0] > 32768 || r[3] - r[1] > 32768)
            throw new IllegalArgumentException("Invalid rectangle size");
    }

    public void step(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) throw new IllegalArgumentException("Invalid frame time");
        advanceTo(elapsed + Math.min(10, seconds));
    }

    /** Sample absolute elapsed time without allowing a stale vsync to rewind motion. */
    public void advanceTo(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) throw new IllegalArgumentException("Invalid frame time");
        elapsed = Math.max(elapsed, seconds);
        if (settled()) terminal();
        else {
            NativeMotion.cubicFrame(initial, elapsed, duration, state);
            if (overlap != null) overlap.apply(elapsed, state);
        }
    }

    public double value(int channel) { return state[channel * 3]; }
    private double size() { return Math.max(1, Math.min(32768, Math.min(value(2) - value(0), value(3) - value(1)))); }
    public float alpha() { return morph.alpha(size()); }
    public float depth() { return (float) value(5); }
    public float radius() { return morph.radius(size()); }
    public float wallpaperInset() { return (float) value(7); }
    public float wallpaperVelocity() { return (float) state[22]; }
    public void inheritDepth(WindowTrajectory previous) {
        initial[15] = state[15] = previous.state[15];
        initial[21] = state[21] = previous.state[21];
    }
    public double[] snapshot() {
        double[] pose = new double[14];
        copySnapshot(pose);
        return pose;
    }
    public void copySnapshot(double[] pose) {
        if (pose == null || pose.length != 14) throw new IllegalArgumentException("Invalid snapshot buffer");
        for (int i = 0; i < 7; i++) {
            pose[i * 2] = state[i * 3];
            pose[i * 2 + 1] = MotionSnapshot.boundedVelocity(state[i * 3 + 1]);
        }
        // Export the rendered morph channels, not temporal alpha or radius.
        double size = size(), velocity = value(2) - value(0) <= value(3) - value(1) ?
            state[7] - state[1] : state[10] - state[4];
        double next = Math.max(1, Math.min(32768, size + velocity * .001));
        pose[8] = morph.alpha(size); pose[12] = morph.radius(size);
        pose[9] = MotionSnapshot.boundedVelocity((morph.alpha(next) - pose[8]) / .001);
        pose[13] = MotionSnapshot.boundedVelocity((morph.radius(next) - pose[12]) / .001);
    }
    public void terminal() {
        elapsed = duration;
        for (int i = 0; i < state.length; i += 3) { state[i] = state[i + 2]; state[i + 1] = 0; }
    }
    public boolean settled() { return elapsed >= duration; }
}
