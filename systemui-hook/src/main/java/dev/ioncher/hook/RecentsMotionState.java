package dev.ioncher.hook;

import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.BackdropMotion;
import dev.ioncher.bridge.CloseMotion;
import dev.ioncher.bridge.WindowTrajectory;
import dev.ioncher.bridge.MotionOverlap;
import dev.ioncher.bridge.MotionBrake;
import dev.ioncher.bridge.MotionSnapshot;
import dev.ioncher.bridge.NativeMotion;

/** Host-testable task pose. No Android handles, ViewRoot, Binder or per-frame heap allocation. */
final class RecentsMotionState {
    final double[] pose;
    private final float[] source, geometry = new float[8], bounds = new float[4], originBounds = new float[4];
    private final double[] inherited;
    private final AnimationSettings settings;
    private MotionBrake brake;
    void brake() { brake = new MotionBrake(pose, backdrop, wallpaperInset, backdropSpeed, wallpaperSpeed); }
    void brakeFrame(double seconds) {
        double[] frame = brake.sample(seconds);
        for (int i = 0; i < 7; i++) { pose[2*i] = frame[3*i]; pose[2*i+1] = frame[3*i+1]; }
        wallpaperInset = (float) frame[21]; wallpaperSpeed = (float) frame[22];
        backdrop = (float) frame[24]; backdropSpeed = (float) frame[25];
    }
    private CloseMotion close;
    private WindowTrajectory opening;
    private float[] icon;
    private float backdrop, backdropOrigin, backdropFrom, backdropSpeed;
    private float wallpaperInset, wallpaperOrigin, wallpaperFrom, wallpaperSpeed;
    private long time, overlapStart;
    private float progress, originProgress, horizontal, originHorizontal;
    private boolean rebased;
    private MotionOverlap dragOverlap, backdropOverlap;
    private final double[] blendFrame = new double[27], rawPrevious = new double[9], backdropFrame = new double[6];

    float backdrop() { return backdrop; }
    float wallpaperInset() { return wallpaperInset; }
    float backdropSpeed() { return backdropSpeed; }
    float wallpaperSpeed() { return wallpaperSpeed; }
    boolean adopting() { return dragOverlap != null; }

    void rebase() { rebase(false); }
    void rebase(boolean continueMotion) {
        System.arraycopy(pose, 0, inherited, 0, pose.length);
        originProgress = progress; originHorizontal = horizontal; rebased = true; time = 0;
        backdropOrigin = backdrop; wallpaperOrigin = wallpaperInset;
        if (continueMotion) adopt(backdropSpeed, wallpaperSpeed);
        else dragOverlap = null;
    }
    void adopt(float opacitySpeed, float insetSpeed) {
        backdropSpeed = opacitySpeed; wallpaperSpeed = insetSpeed;
        dragOverlap = MotionOverlap.gesture(pose, backdrop, wallpaperInset, opacitySpeed, insetSpeed);
        overlapStart = 0;
    }

    RecentsMotionState(float[] source, double[] initial) {
        this(source, initial, 1f, BackdropMotion.CLOSE_INSET);
    }
    RecentsMotionState(float[] source, double[] initial, float initialBackdrop, float initialWallpaperInset) {
        this(source, initial, initialBackdrop, initialWallpaperInset, AnimationSettings.DEFAULT);
    }
    RecentsMotionState(float[] source, double[] initial, float initialBackdrop, float initialWallpaperInset,
                       AnimationSettings settings) {
        this.settings = settings;
        backdrop = backdropOrigin = initialBackdrop;
        wallpaperInset = wallpaperOrigin = initialWallpaperInset;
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
        float eased = BackdropMotion.ease(progress);
        float opacity = BackdropMotion.interpolate(backdropOrigin, 1f, eased);
        float inset = BackdropMotion.interpolate(wallpaperOrigin, settings.closingInset(), eased);
        if (rebased) NativeMotion.rect(geometry, originProgress, true, originHorizontal, originBounds);
        double seconds = (nanos - time) / 1e9;
        boolean sampled = time != 0 && seconds >= .001 && seconds <= .1;
        if (dragOverlap != null && overlapStart == 0) overlapStart = nanos;
        for (int i = 0; i < 9; i++) {
            double value = i == 7 ? inset : i == 8 ? opacity : progress == 0 ? inherited[i * 2] :
                i < 4 ? bounds[i] + (inherited[i * 2] - (rebased ? originBounds[i] : source[i])) * (1 - progress) :
                i == 4 ? inherited[8] + (1 - inherited[8]) * progress :
                i == 5 ? inherited[10] + (1 - inherited[10]) * progress :
                inherited[12] + (Math.min(bounds[2]-bounds[0], bounds[3]-bounds[1]) * .045 * progress - inherited[12]) * progress;
            double speed = sampled ? bounded((value - rawPrevious[i]) / seconds) : 0;
            rawPrevious[i] = value;
            if (dragOverlap != null) {
                blendFrame[3*i] = value;
                blendFrame[3*i+1] = speed;
            } else if (i < 7) {
                pose[2*i] = value;
                pose[2*i+1] = progress == 0 && !sampled ? inherited[2*i+1] : speed;
            } else if (i == 7) {
                wallpaperInset = inset; wallpaperSpeed = (float) speed;
            } else {
                backdrop = opacity; backdropSpeed = (float) speed;
            }
        }
        if (dragOverlap != null) {
            double elapsed = Math.max(0, (nanos - overlapStart) / 1e9);
            dragOverlap.apply(elapsed, blendFrame);
            for (int i = 0; i < 7; i++) {
                pose[2*i] = blendFrame[3*i]; pose[2*i+1] = bounded(blendFrame[3*i+1]);
            }
            wallpaperInset = (float) blendFrame[21]; wallpaperSpeed = (float) blendFrame[22];
            backdrop = (float) blendFrame[24]; backdropSpeed = (float) blendFrame[25];
            if (elapsed >= MotionOverlap.SECONDS) dragOverlap = null;
        }
        time = nanos; this.progress = rebased ? Math.max(0, Math.min(1, originProgress + (1-originProgress)*progress)) : progress;
        this.horizontal = rebased ? Math.max(-1, Math.min(1, originHorizontal + horizontal)) : horizontal;
    }
    private static double bounded(double value) { return Math.max(-100000, Math.min(100000, value)); }

    long close(float[] target, float speed) { return close(target, speed, false); }
    long close(float[] target, float speed, boolean continuing) {
        double size = Math.min(target[2]-target[0], target[3]-target[1]);
        icon = target;
        continuing |= adopting();
        dragOverlap = null;
        close = new CloseMotion(pose, new double[]{target[0],target[1],target[2],target[3],0,0,size*.22},
            Math.max(source[2]-source[0], source[3]-source[1]), speed, continuing, settings);
        retargetBackdrop(backdrop, wallpaperInset, continuing);
        return close.durationMillis();
    }
    void closeFrame(double seconds) {
        double[] frame = close.sample(seconds);
        for (int i = 0; i < 7; i++) { pose[i*2] = frame[i*3]; pose[i*2+1] = frame[i*3+1]; }
        sampleBackdrop(seconds, close.durationMillis(), 0f, 0f);
    }
    void icon(float[] bounds) { icon = bounds; }
    void reopen() { reopen(backdrop, wallpaperInset, true); }
    void reopen(float initialBackdrop, float initialWallpaperInset) { reopen(initialBackdrop, initialWallpaperInset, false); }
    void reopen(float initialBackdrop, float initialWallpaperInset, boolean continuing) {
        dragOverlap = null;
        retargetBackdrop(initialBackdrop, initialWallpaperInset, continuing);
        opening = new WindowTrajectory(source, icon != null ? icon : source, true, pose, wallpaperInset, 0f, continuing, settings);
    }
    void reopen(float initialBackdrop, float initialInset, float fromBackdropSpeed, float fromInsetSpeed,
                boolean continuingWindow) {
        dragOverlap = null;
        backdropSpeed = fromBackdropSpeed; wallpaperSpeed = fromInsetSpeed;
        retargetBackdrop(initialBackdrop, initialInset, true);
        opening = new WindowTrajectory(source, icon != null ? icon : source, true, pose, wallpaperInset, 0f,
            continuingWindow, settings);
    }
    boolean reopenFrame(double seconds) {
        opening.advanceTo(seconds);
        opening.copySnapshot(pose);
        sampleBackdrop(seconds, opening.durationMillis(), 1f, settings.openingInset());
        return opening.settled();
    }
    private void retargetBackdrop(float opacity, float inset, boolean continuing) {
        backdrop = backdropFrom = opacity; wallpaperInset = wallpaperFrom = inset;
        backdropOverlap = continuing ? MotionOverlap.backdrop(opacity, inset, backdropSpeed, wallpaperSpeed) : null;
    }
    private void sampleBackdrop(double seconds, long duration, float opacity, float inset) {
        double t = Math.max(0, Math.min(1, seconds * 1000 / duration));
        float eased = BackdropMotion.fade(t), slope = (float) (BackdropMotion.fadeSlope(t) * 1000 / duration);
        backdrop = BackdropMotion.interpolate(backdropFrom, opacity, eased);
        wallpaperInset = BackdropMotion.interpolate(wallpaperFrom, inset, eased);
        backdropSpeed = (opacity - backdropFrom) * slope;
        wallpaperSpeed = (inset - wallpaperFrom) * slope;
        if (backdropOverlap != null && seconds < MotionOverlap.SECONDS) {
            backdropFrame[0]=backdrop; backdropFrame[1]=backdropSpeed;
            backdropFrame[3]=wallpaperInset; backdropFrame[4]=wallpaperSpeed;
            backdropOverlap.apply(seconds, backdropFrame);
            backdrop=(float)backdropFrame[0]; backdropSpeed=(float)backdropFrame[1];
            wallpaperInset=(float)backdropFrame[3]; wallpaperSpeed=(float)backdropFrame[4];
        }
    }
}
