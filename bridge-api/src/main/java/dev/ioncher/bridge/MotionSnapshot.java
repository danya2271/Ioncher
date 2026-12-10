package dev.ioncher.bridge;

/** Seven {value, velocity} channels: screen bounds, visible alpha, depth and corner radius. */
public final class MotionSnapshot {
    private MotionSnapshot() {}
    public static void validate(double[] motion) {
        if (motion == null || motion.length != 14) throw new IllegalArgumentException("Invalid motion snapshot");
        for (int i = 0; i < motion.length; i++) {
            if (!Double.isFinite(motion[i]) || Math.abs(motion[i]) > (i % 2 == 1 ? 100000 : 32768))
                throw new IllegalArgumentException("Unbounded motion snapshot");
        }
        if (motion[4] - motion[0] < 1 || motion[6] - motion[2] < 1 ||
            motion[4] - motion[0] > 32768 || motion[6] - motion[2] > 32768 ||
            motion[8] < 0 || motion[8] > 1 || motion[10] < 0 || motion[10] > 1 ||
            motion[12] < 0 || motion[12] > 4096)
            throw new IllegalArgumentException("Invalid motion snapshot channels");
    }

    static double boundedVelocity(double value) { return Math.max(-100000, Math.min(100000, value)); }

    /** The first Bezier control is start + v*T/3. Keep it a valid rectangle as well. */
    static void limitWindowVelocity(double[] triples, double duration) {
        for (int axis = 0; axis < 4; axis++) {
            int i = axis * 3;
            double limit = 3 * (triples[i + 2] - triples[i]) / duration;
            triples[i + 1] = Math.max(Math.min(0, limit), Math.min(Math.max(0, limit), triples[i + 1]));
        }
        for (int i = 0; i <= 3; i += 3) {
            int j = i + 6;
            double startSize = triples[j] - triples[i];
            double controlInset = (triples[j + 1] - triples[i + 1]) * duration / 3;
            if (startSize + controlInset < 1 || startSize + controlInset > 32768) {
                double bound = controlInset < 0 ? 1 : 32768;
                double scale = Math.max(0, (bound - startSize) / controlInset);
                triples[i + 1] *= scale;
                triples[j + 1] *= scale;
            }
        }
    }
}
