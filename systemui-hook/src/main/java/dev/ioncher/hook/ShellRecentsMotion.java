package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Choreographer;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.Protocol;
import java.util.List;

/** Shell's frame clock owns finger tracking and HOME. Launcher views cannot stall app surfaces. */
final class ShellRecentsMotion implements Choreographer.FrameCallback {
    interface Output {
        void frame(int[] tasks, RectF[] bounds, float[] alpha, float[] radius, float depth,
                   int destination, IFrameCommit committed);
        void takeover(Bundle[] poses, float progress, int destination, float velocity, float horizontal);
        void complete(boolean home);
        void failed();
    }
    private final Output output;
    private final Choreographer clock;
    private final RecentsMotionState[] states;
    private final float[][] icons;
    private final int[] tasks;
    private final RectF[] bounds;
    private final float[] alpha, radius;
    private float progress, velocity, horizontal;
    private int destination = Protocol.GESTURE_DRAG;
    private boolean queued, settling, reopening;
    private volatile boolean closed, endpoint, catchRequested, reopenRequested;
    private long generation;
    synchronized boolean canCatch() { return !closed && !endpoint && !catchRequested && !reopenRequested; }
    synchronized boolean requestCatch() {
        if (!canCatch()) return false;
        catchRequested = true; return true;
    }
    synchronized void catchGesture() {
        if (closed || endpoint) return;
        generation++;
        catchRequested = false;
        clock.removeFrameCallback(this); queued = false; settling = reopening = false; duration = 0;
        for (RecentsMotionState state : states) state.rebase();
        progress = velocity = horizontal = 0; destination = Protocol.GESTURE_DRAG;
    }
    synchronized boolean requestReopen() {
        if (!canCatch() || destination != Protocol.GESTURE_HOME) return false;
        reopenRequested = true; return true;
    }
    synchronized boolean reopening() { return reopening || reopenRequested; }
    synchronized void cancelReopenRequest() {
        if (!reopenRequested || closed || endpoint) return;
        reopenRequested = false;
        if (!queued) { queued = true; clock.postFrameCallback(this); }
    }
    synchronized void reopen() {
        if (closed || endpoint || !reopenRequested) return;
        generation++; reopenRequested = false;
        clock.removeFrameCallback(this); queued = false;
        settling = reopening = true; started = 0;
        destination = Protocol.GESTURE_CANCEL;
        for (RecentsMotionState state : states) state.reopen();
        queued = true; clock.postFrameCallback(this);
    }
    private long started, duration;
    ShellRecentsMotion(List<Bundle> input, Output output) {
        this.output = output; clock = Choreographer.getInstance();
        int count = input.size();
        states = new RecentsMotionState[count]; icons = new float[count][];
        tasks = new int[count]; bounds = new RectF[count]; alpha = new float[count]; radius = new float[count];
        for (int i = 0; i < count; i++) {
            Bundle task = input.get(i); Rect source = task.getParcelable("bounds", Rect.class);
            if (source == null || source.isEmpty()) throw new IllegalArgumentException("Missing source");
            tasks[i] = task.getInt("taskId"); bounds[i] = new RectF();
            states[i] = new RecentsMotionState(rect(source), task.getDoubleArray("motion"));
            Rect icon = task.getParcelable("icon", Rect.class);
            if (icon != null) icons[i] = rect(icon);
            else {
                float w = source.width() * .16f, h = source.height() * .16f;
                icons[i] = new float[]{source.exactCenterX()-w/2, source.bottom-h,
                    source.exactCenterX()+w/2, source.bottom};
            }
        }
    }
    private static float[] rect(Rect rect) { return new float[]{rect.left,rect.top,rect.right,rect.bottom}; }
    void update(float progress, int destination, float velocity, float horizontal) {
        if (closed || endpoint || settling) return;
        this.progress = progress; this.destination = destination; this.velocity = velocity; this.horizontal = horizontal;
        if (!queued) { queued = true; clock.postFrameCallback(this); }
    }
    @Override public synchronized void doFrame(long nanos) {
        queued = false;
        if (closed || endpoint || catchRequested || reopenRequested) return;
        try {
            if (!settling) {
                for (RecentsMotionState state : states) state.drag(progress, horizontal, nanos);
                if (destination != Protocol.GESTURE_DRAG && destination != Protocol.GESTURE_HOME) {
                    publish(null);
                    Bundle[] poses = new Bundle[states.length];
                    for (int i = 0; i < states.length; i++) {
                        poses[i] = new Bundle(); poses[i].putInt("taskId", tasks[i]);
                        poses[i].putDoubleArray("motion", states[i].pose.clone());
                    }
                    closed = true;
                    output.takeover(poses, progress, destination, velocity, horizontal);
                    return;
                }
                if (destination == Protocol.GESTURE_HOME) {
                    started = nanos; settling = true;
                    for (int i = 0; i < states.length; i++) duration = Math.max(duration, states[i].close(icons[i], velocity));
                }
            }
            if (settling) {
                if (reopening && started == 0) started = nanos;
                double seconds = Math.max(0, (nanos - started) / 1e9);
                for (RecentsMotionState state : states) {
                    if (reopening) state.reopenFrame(seconds); else state.closeFrame(seconds);
                }
                if (seconds >= (reopening ? .38 : duration / 1000.0)) {
                    synchronized (this) {
                        if (catchRequested || closed) return;
                        endpoint = true;
                    }
                    long token = generation;
                    boolean home = !reopening;
                    java.util.concurrent.atomic.AtomicBoolean acknowledged = new java.util.concurrent.atomic.AtomicBoolean();
                    publish(new IFrameCommit.Stub() {
                        @Override public void committed(long id) {
                            if (!closed && token == generation && acknowledged.compareAndSet(false, true)) output.complete(home);
                        }
                    });
                    return;
                }
            }
            publish(null);
            if (settling && !closed) { queued = true; clock.postFrameCallback(this); }
        } catch (RuntimeException failure) { close(); output.failed(); }
    }
    private void publish(IFrameCommit commit) {
        for (int i = 0; i < states.length; i++) {
            double[] pose = states[i].pose;
            bounds[i].set((float)pose[0],(float)pose[2],(float)pose[4],(float)pose[6]);
            alpha[i] = (float)Math.max(0, Math.min(1, pose[8])); radius[i] = (float)Math.max(0, Math.min(4096, pose[12]));
        }
        output.frame(tasks, bounds, alpha, radius, (float)Math.max(0, Math.min(1, states[0].pose[10])), destination, commit);
    }
    synchronized void close() { closed = true; generation++; clock.removeFrameCallback(this); queued = false; }
}
