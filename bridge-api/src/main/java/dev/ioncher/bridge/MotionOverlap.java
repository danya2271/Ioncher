package dev.ioncher.bridge;

/** A short overlap of two motions, from the rendered pose/velocity to the new driver. */
public final class MotionOverlap {
    public static final double SECONDS = .064;
    private static final double STOP_TIME = SECONDS / 3;
    private final double[] brake;

    private MotionOverlap(int channels) { brake = new double[channels * 3]; }

    /** START triples: bounds, alpha, depth, radius, then optional zoom and opacity. */
    static MotionOverlap window(double[] initial, boolean backdrop) {
        MotionOverlap overlap = new MotionOverlap(initial.length / 3);
        for (int i = 0; i < initial.length; i += 3) {
            int channel = i / 3;
            double min = channel < 4 ? -32768 : 0;
            double max = channel < 4 ? 32768 : channel == 6 ? 4096 : channel == 7 ? AnimationSettings.MAX_INSET : 1;
            double velocity = channel < 4 || (backdrop && channel != 4 && channel != 6) ? initial[i+1] : 0;
            overlap.lane(channel, initial[i], velocity, min, max);
        }
        for (int i = 0; i <= 3; i += 3) {
            int j = i + 6;
            double size = overlap.brake[j+2] - overlap.brake[i+2];
            if (size >= 1 && size <= 32768) continue;
            double startSize = overlap.brake[j] - overlap.brake[i];
            double scale = Math.max(0, ((size < 1 ? 1 : 32768) - startSize) / (size - startSize));
            overlap.brake[i+2] = overlap.brake[i] + (overlap.brake[i+2] - overlap.brake[i]) * scale;
            overlap.brake[j+2] = overlap.brake[j] + (overlap.brake[j+2] - overlap.brake[j]) * scale;
        }
        return overlap;
    }

    /** Gesture adoption also carries the independently presented backdrop, not launcher panel depth. */
    public static MotionOverlap gesture(double[] pose, float opacity, float inset, float opacitySpeed, float insetSpeed) {
        MotionSnapshot.validate(pose);
        double[] initial = new double[27];
        for (int i = 0; i < 7; i++) {
            initial[i * 3] = pose[i * 2]; initial[i * 3 + 1] = pose[i * 2 + 1];
        }
        initial[21] = inset; initial[22] = insetSpeed;
        initial[24] = opacity; initial[25] = opacitySpeed;
        return window(initial, true);
    }

    public static MotionOverlap backdrop(float opacity, float inset, float opacitySpeed, float insetSpeed) {
        MotionOverlap overlap = new MotionOverlap(2);
        overlap.lane(0, opacity, opacitySpeed, 0, 1);
        overlap.lane(1, inset, insetSpeed, 0, AnimationSettings.MAX_INSET);
        return overlap;
    }

    private void lane(int i, double value, double velocity, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max || !Double.isFinite(velocity))
            throw new IllegalArgumentException("Invalid overlap start");
        brake[i*3] = value;
        brake[i*3+2] = Math.max(min, Math.min(max, value + MotionSnapshot.boundedVelocity(velocity)*STOP_TIME));
    }

    /** In-place numeric triples of the incoming frame. No Android work or allocations. */
    public void apply(double seconds, double[] frame) {
        if (seconds < SECONDS) NativeMotion.overlapFrame(brake, seconds, SECONDS, frame);
    }
}
