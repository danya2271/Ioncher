package dev.ioncher.hook;

import dev.ioncher.bridge.BackdropMotion;
import dev.ioncher.bridge.CloseMotion;
import dev.ioncher.bridge.WindowTrajectory;
import dev.ioncher.bridge.MotionSnapshot;
import dev.ioncher.bridge.NativeMotion;

/** Host-testable task pose. No Android handles, ViewRoot, Binder or per-frame heap allocation. */
final class RecentsMotionState {
    final double[] pose;
    private final float[] source, geometry = new float[8], bounds = new float[4], originBounds = new float[4];
    private final double[] inherited;
    private CloseMotion close;
    private float backdrop, backdropOrigin, backdropFrom;

    float backdrop() { return backdrop; }

    private long time;
    private float progress, originProgress, originHorizontal;
    private boolean rebased;
    private final double[] opening = new double[21];
    private double openingElapsed;
    private dev.ioncher.bridge.IconMorph openingMorph;
    private float targetSize;
    void rebase() {
        System.arraycopy(pose, 0, inherited, 0, pose.length);
        originProgress = progress; originHorizontal = horizontal; rebased = true; time = 0;
        backdropOrigin = backdrop;
    }
    private float horizontal;

    RecentsMotionState(float[] source, double[] initial) {
        this(source, initial, 1f);
    }
    RecentsMotionState(float[] source, double[] initial, float initialBackdrop) {
        backdrop = backdropOrigin = initialBackdrop;
        if (source == null || source.length != 4) throw new IllegalArgumentException("Source required");
        this.source = source.clone();
        pose = initial == null ? new double[]{source[0],0,source[1],0,source[2],0,source[3],0,1,0,0,0,0,0} : initial.clone();
        MotionSnapshot.validate(pose);
        inherited = pose.clone();
        System.arraycopy(source, 0, geometry, 0, 4); System.arraycopy(source, 0, geometry, 4, 4);
    }
    void drag(float progress, float horizontal, long nanos) {
        NativeMotion.rect(geometry, rebased ? Math.max(0, Math.min(1, originProgress + (1-originProgress)*progress)) : progress,
            true, rebased ? Math.max(-1, Math.min(1, originHorizontal + horizontal)) : horizontal, bounds);
        // A regular HOME gesture starts behind the open app at its launch endpoint.
        // When caught mid-flight, the new drag starts at the exact inherited backdrop.
        backdrop = BackdropMotion.blend(backdropOrigin, 1f, progress);
        if (progress == 0) {
            System.arraycopy(inherited, 0, pose, 0, pose.length);
            time = nanos; this.progress = originProgress; this.horizontal = originHorizontal;
            return;
        }
        double seconds = (nanos - time) / 1e9;
        if (rebased) NativeMotion.rect(geometry, originProgress, true, originHorizontal, originBounds);
        for (int i = 0; i < 7; i++) {
            double value = i < 4 ? bounds[i] + (inherited[i * 2] - (rebased ? originBounds[i] : source[i])) * (1 - progress) :
                i == 4 ? inherited[8] + (1 - inherited[8]) * progress :
                i == 5 ? inherited[10] + (1 - inherited[10]) * progress :
                inherited[12] + (Math.min(bounds[2]-bounds[0], bounds[3]-bounds[1]) * .045 * progress - inherited[12]) * progress;
            if (time != 0 && seconds >= .001 && seconds <= .1 && !(this.progress == 0 && progress == 0))
                pose[i * 2 + 1] = Math.max(-100000, Math.min(100000, (value - pose[i * 2]) / seconds));
            pose[i * 2] = value;
        }
        time = nanos; this.progress = rebased ? Math.max(0, Math.min(1, originProgress + (1-originProgress)*progress)) : progress;
        this.horizontal = rebased ? Math.max(-1, Math.min(1, originHorizontal + horizontal)) : horizontal;
    }
    long close(float[] target, float speed) {
        double size = Math.min(target[2]-target[0], target[3]-target[1]);
        targetSize = (float)size;
        close = new CloseMotion(pose, new double[]{target[0],target[1],target[2],target[3],0,0,size*.22},
            Math.max(source[2]-source[0], source[3]-source[1]), speed);
        backdropFrom = backdrop;
        return close.durationMillis();
    }
    void closeFrame(double seconds) {
        double[] frame = close.sample(seconds);
        for (int i = 0; i < 7; i++) { pose[i*2] = frame[i*3]; pose[i*2+1] = frame[i*3+1]; }
        backdrop = BackdropMotion.sample(backdropFrom, 0f, seconds, close.durationMillis());
    }
    void iconSize(float size) { targetSize=size; }
    void reopen() { reopen(backdrop); }
    void reopen(float initialBackdrop) {
        backdrop = backdropFrom = initialBackdrop;
        openingElapsed = 0;
        double size=Math.min(pose[4]-pose[0],pose[6]-pose[2]);
        openingMorph=new dev.ioncher.bridge.IconMorph(Math.min(source[2]-source[0],source[3]-source[1]),
            targetSize>0?targetSize:size,size,true,pose[8],pose[12]);
        for (int i = 0; i < 7; i++) {
            double target = i < 4 ? source[i] : i < 6 ? 1 : 0;
            double delta = target - pose[i * 2];
            double velocity = pose[i * 2 + 1];
            double limit = 2 * Math.PI * 5.2 * delta;
            opening[i * 3] = pose[i * 2];
            opening[i * 3 + 1] = Math.max(Math.min(0, limit), Math.min(Math.max(0, limit), velocity));
            opening[i * 3 + 2] = target;
        }
    }
    boolean reopenFrame(double seconds) {
        double delta = Math.max(0, seconds - openingElapsed);
        openingElapsed = Math.max(openingElapsed, seconds);
        NativeMotion.springStep(opening, Math.min(10, delta), 5.2);
        boolean finished = seconds >= WindowTrajectory.OPEN_MILLIS / 1000.0;
        backdrop = BackdropMotion.sample(backdropFrom, 1f, seconds, WindowTrajectory.OPEN_MILLIS);
        for (int i = 0; i < 7; i++) {
            pose[i * 2] = finished ? opening[i * 3 + 2] : opening[i * 3];
            pose[i * 2 + 1] = finished ? 0 : opening[i * 3 + 1];
        }
        double size=Math.min(pose[4]-pose[0],pose[6]-pose[2]);
        pose[8]=openingMorph.alpha(size);pose[12]=openingMorph.radius(size);
        return finished;
    }
}
