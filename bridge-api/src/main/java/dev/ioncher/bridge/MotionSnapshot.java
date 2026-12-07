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
}
