package dev.ioncher.bridge;

/** A short coast to rest while a HOME tap becomes a launch. Only bounded numeric state. */
public final class MotionBrake {
    public static final double SECONDS = .064;
    private final double[] anchor = new double[27], frame = new double[27];

    public MotionBrake(double[] pose, float opacity, float inset, float opacitySpeed, float insetSpeed) {
        MotionSnapshot.validate(pose);
        for (int i = 0; i < 9; i++) {
            double value = i < 7 ? pose[i*2] : i == 7 ? inset : opacity;
            double velocity = i < 7 ? pose[i*2+1] : i == 7 ? insetSpeed : opacitySpeed;
            double min = i < 4 ? -32768 : 0;
            double max = i < 4 ? 32768 : i == 6 ? 4096 : i == 7 ? AnimationSettings.MAX_INSET : 1;
            if (!Double.isFinite(value) || value < min || value > max || !Double.isFinite(velocity))
                throw new IllegalArgumentException("Invalid brake start");
            anchor[3*i] = value;
            anchor[3*i+2] = Math.max(min, Math.min(max, value + MotionSnapshot.boundedVelocity(velocity)*SECONDS/3));
        }
        // A common factor keeps both dimensions and every channel inside their convex bounds.
        double scale = 1;
        for (int i = 0; i < 2; i++) {
            int j = i + 2;
            double size = anchor[3*j] - anchor[3*i];
            double change = anchor[3*j+2] - anchor[3*i+2] - size;
            if (size + change < 1 || size + change > 32768)
                scale = Math.min(scale, ((change < 0 ? 1 : 32768) - size) / change);
        }
        for (int i = 0; i < 27; i += 3) {
            anchor[i+2] = anchor[i] + (anchor[i+2] - anchor[i])*scale;
            anchor[i+1] = (anchor[i+2] - anchor[i])*3/SECONDS;
        }
    }
    /** Reuses the same nine triples: bounds, alpha, depth, radius, wallpaper inset, opacity. */
    public double[] sample(double seconds) {
        NativeMotion.brakeFrame(anchor, seconds, SECONDS, frame);
        return frame;
    }
}
