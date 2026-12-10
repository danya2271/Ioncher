package dev.ioncher.bridge;

/** Bounded finite HOME trajectory, shared by Shell and launcher; sampling uses the C++ backend. */
public final class CloseMotion {
    private final double[] initial = new double[21], output = new double[21];
    private final long duration;
    private final IconMorph morph;
    private final MotionOverlap overlap;
    public CloseMotion(double[] pose, double[] target, double referenceExtent, double releaseSpeed) {
        this(pose, target, referenceExtent, releaseSpeed, false);
    }
    public CloseMotion(double[] pose, double[] target, double referenceExtent, double releaseSpeed, boolean continuing) {
        this(pose, target, referenceExtent, releaseSpeed, continuing, AnimationSettings.DEFAULT);
    }
    public CloseMotion(double[] pose, double[] target, double referenceExtent, double releaseSpeed,
                       boolean continuing, AnimationSettings settings) {
        MotionSnapshot.validate(pose);
        if (target == null || target.length != 7 || target[2]-target[0]<1 || target[3]-target[1]<1 || target[2]-target[0]>32768 ||
            target[3]-target[1]>32768 || !Double.isFinite(referenceExtent) || referenceExtent < 1 ||
            !Double.isFinite(releaseSpeed) || Math.abs(releaseSpeed) > 8)
            throw new IllegalArgumentException("Invalid close trajectory");
        double remaining = 0, speed = Math.abs(releaseSpeed);
        for (int i = 0; i < 4; i++) {
            remaining = Math.max(remaining, Math.abs(target[i] - pose[i * 2]) / referenceExtent);
            double toward = Math.signum(target[i] - pose[i * 2]) * pose[i * 2 + 1] / referenceExtent;
            speed = Math.max(speed, toward);
        }
        double size=Math.min(pose[4]-pose[0],pose[6]-pose[2]);
        morph=new IconMorph(size,Math.min(target[2]-target[0],target[3]-target[1]),size,false,pose[8],pose[12]);
        duration = settings.duration(NativeMotion.settlementMillis((float) Math.min(1, remaining), (float) Math.min(8, speed)));
        for (int i = 0; i < 7; i++) {
            if (!Double.isFinite(target[i]) || Math.abs(target[i]) > 32768)
                throw new IllegalArgumentException("Unbounded close target");
            initial[i * 3] = pose[i * 2];
            initial[i * 3 + 1] = pose[i * 2 + 1];
            initial[i * 3 + 2] = target[i];
        }
        overlap = continuing ? MotionOverlap.window(initial, false) : null;
        MotionSnapshot.limitWindowVelocity(initial, duration / 3000.0);
    }
    public long durationMillis() { return duration; }
    public double[] sample(double seconds) {
        NativeMotion.quadraticFrame(initial, seconds, duration / 1000.0, true, output);
        if (overlap != null) overlap.apply(seconds, output);
        for (int i = 1; i < output.length; i += 3) output[i] = MotionSnapshot.boundedVelocity(output[i]);
        if(seconds>=duration/1000.0) return output;
        double size=Math.max(1,Math.min(32768,Math.min(output[6]-output[0],output[9]-output[3])));
        boolean width=output[6]-output[0]<=output[9]-output[3];
        double velocity=width?output[7]-output[1]:output[10]-output[4];
        output[12]=morph.alpha(size);output[18]=morph.radius(size);
        output[13]=MotionSnapshot.boundedVelocity((morph.alpha(nextSize(size, velocity))-output[12])/.001);
        output[19]=MotionSnapshot.boundedVelocity((morph.radius(nextSize(size, velocity))-output[18])/.001);
        return output;
    }
    private static double nextSize(double size, double velocity) {
        return Math.max(1, Math.min(32768, size + velocity * .001));
    }
}
