package dev.ioncher.bridge;

/** Bounded finite HOME trajectory, shared by Shell and launcher; sampling uses the C++ backend. */
public final class CloseMotion {
    private final double[] initial = new double[21], output = new double[21];
    private final long duration;
    public CloseMotion(double[] pose, double[] target, double referenceExtent, double releaseSpeed) {
        MotionSnapshot.validate(pose);
        if (target == null || target.length != 7 || !Double.isFinite(referenceExtent) || referenceExtent < 1 ||
            !Double.isFinite(releaseSpeed) || Math.abs(releaseSpeed) > 8)
            throw new IllegalArgumentException("Invalid close trajectory");
        double remaining = 0, speed = Math.abs(releaseSpeed);
        for (int i = 0; i < 4; i++) {
            remaining = Math.max(remaining, Math.abs(target[i] - pose[i * 2]) / referenceExtent);
            double toward = Math.signum(target[i] - pose[i * 2]) * pose[i * 2 + 1] / referenceExtent;
            speed = Math.max(speed, toward);
        }
        duration = NativeMotion.settlementMillis((float) Math.min(1, remaining), (float) Math.min(8, speed));
        for (int i = 0; i < 7; i++) {
            if (!Double.isFinite(target[i]) || Math.abs(target[i]) > 32768)
                throw new IllegalArgumentException("Unbounded close target");
            double delta = target[i] - pose[i * 2];
            double limit = 3 * delta / (duration / 1000.0);
            // Preserve useful incoming momentum. Opposite/excessive velocity must not
            // send a closing icon away from HOME or beyond its target.
            double velocity = Math.max(Math.min(0, limit), Math.min(Math.max(0, limit), pose[i * 2 + 1]));
            initial[i * 3] = pose[i * 2]; initial[i * 3 + 1] = velocity; initial[i * 3 + 2] = target[i];
        }
        for (int axis = 0; axis < 2; axis++) {
            int first = axis * 3 + 1, last = (axis + 2) * 3 + 1;
            double minimum = -3 * (pose[(axis + 2) * 2] - pose[axis * 2] - 1) / (duration / 1000.0);
            double difference = initial[last] - initial[first];
            if (difference < minimum) {
                double factor = Math.max(0, minimum / difference);
                initial[first] *= factor; initial[last] *= factor;
            }
        }
    }
    public long durationMillis() { return duration; }
    public double[] sample(double seconds) {
        NativeMotion.quadraticFrame(initial, seconds, duration / 1000.0, true, output);
        return output;
    }
}
