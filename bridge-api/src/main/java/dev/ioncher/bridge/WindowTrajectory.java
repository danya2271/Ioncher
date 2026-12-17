package dev.ioncher.bridge;

/** Shared spring opening and quick HOME return with an independent backdrop clock. */
public final class WindowTrajectory {
    public static final long CLOSE_MILLIS = 260, OPEN_MILLIS = 380;
    private static final double OPEN_HZ = 5.2;
    private final double[] state = new double[24], initial;
    private final boolean opening, carryVelocity;
    private final double duration, frequency;
    private final long durationMillis;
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
        this(source, icon, opening, snapshot, wallpaperInset, wallpaperSpeed, continuing, AnimationSettings.DEFAULT);
    }

    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot, float wallpaperInset,
                            float wallpaperSpeed, boolean continuing, AnimationSettings settings) {
        this(source, icon, opening, snapshot, wallpaperInset, wallpaperSpeed, continuing, settings, false);
    }

    /** An opaque task expands from its actual overview card, never from icon artwork. */
    public static WindowTrajectory fromOverview(float[] source, float[] card, float radius, AnimationSettings settings) {
        if (!Float.isFinite(radius) || radius < 0 || radius > 4096)
            throw new IllegalArgumentException("Invalid card radius");
        rect(card);
        double[] pose = {card[0],0,card[1],0,card[2],0,card[3],0,1,0,0,0,radius,0};
        return new WindowTrajectory(source, card, true, pose, 0f, 0f, false, settings, true);
    }

    private WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot, float wallpaperInset,
                             float wallpaperSpeed, boolean continuing, AnimationSettings settings, boolean overview) {
        rect(source); rect(icon);
        if (!Float.isFinite(wallpaperInset) || wallpaperInset < 0 || wallpaperInset > AnimationSettings.MAX_INSET)
            throw new IllegalArgumentException("Invalid wallpaper inset");
        this.opening = opening;
        carryVelocity = snapshot != null;
        durationMillis = settings.duration(opening ? OPEN_MILLIS : CLOSE_MILLIS);
        duration = durationMillis / 1000.0;
        frequency = OPEN_HZ * OPEN_MILLIS / durationMillis;
        float[] from = opening ? icon : source, to = opening ? source : icon;
        double iconRadius = Math.min(icon[2] - icon[0], icon[3] - icon[1]) * IconMorph.ICON_RADIUS_FRACTION;
        for (int i = 0; i < 4; i++) {
            state[i * 3] = from[i];
            state[i * 3 + 2] = to[i];
        }
        state[12] = state[15] = opening ? 0 : 1;
        state[14] = opening ? 1 : 0;
        state[17] = opening && !overview ? 1 : 0;
        state[18] = opening ? iconRadius : 0;
        state[20] = opening ? 0 : iconRadius;
        state[21] = wallpaperInset;
        state[23] = opening && !overview ? settings.openingInset() : 0;
        if (snapshot != null) {
            MotionSnapshot.validate(snapshot);
            for (int i = 0; i < 7; i++) state[i * 3] = snapshot[i * 2];
            // Only geometry carries momentum. Opacity and zoom ease independently;
            // alpha and radius are still driven by the size morph.
            for (int i = 0; i < 4; i++) state[i * 3 + 1] = snapshot[i * 2 + 1];
        }
        morph = overview ? null : new IconMorph(Math.min(source[2] - source[0], source[3] - source[1]),
            Math.min(icon[2] - icon[0], icon[3] - icon[1]), size(), opening, state[12], state[18]);
        if (continuing && snapshot != null) {
            state[16] = snapshot[11];
            state[22] = wallpaperSpeed;
            overlap = MotionOverlap.window(state, true);
            // The new backdrop clock starts from rest; the old momentum is blended over it.
            state[16] = state[22] = 0;
        } else overlap = null;
        MotionSnapshot.limitWindowVelocity(state, opening ? 1 / (2 * Math.PI * frequency) : duration / 3);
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
        if (settled()) {
            terminal();
            return;
        }
        if (opening) {
            // Sample the unblended spring at absolute time. A displayed overlap frame
            // must never become the spring's next input or slow the opening down.
            System.arraycopy(initial, 0, state, 0, initial.length);
            NativeMotion.springStep(state, elapsed, frequency);
        } else NativeMotion.quadraticFrame(initial, elapsed, duration, carryVelocity, state);
        double t = elapsed / duration;
        // Zoom and blur ease out until the committed endpoint, not until the window's
        // spring has nearly reached its bounds.
        float eased = BackdropMotion.fade(t);
        double slope = BackdropMotion.fadeSlope(t) / duration;
        state[15] = BackdropMotion.interpolate((float) initial[15], (float) initial[17], eased);
        state[16] = (initial[17] - initial[15]) * slope;
        state[21] = BackdropMotion.interpolate((float) initial[21], (float) initial[23], eased);
        state[22] = (initial[23] - initial[21]) * slope;
        if (overlap != null) overlap.apply(elapsed, state);
    }

    public double value(int channel) { return state[channel * 3]; }
    private double size() { return Math.max(1, Math.min(32768, Math.min(value(2) - value(0), value(3) - value(1)))); }
    public float alpha() { return morph == null ? 1f : morph.alpha(size()); }
    public float depth() { return (float) value(5); }
    public float radius() { return morph == null ? (float) value(6) : morph.radius(size()); }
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
        if (morph == null) return; // Card alpha and corners are already spring channels.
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
    public long durationMillis() { return durationMillis; }
    public boolean settled() { return elapsed >= duration; }
}
