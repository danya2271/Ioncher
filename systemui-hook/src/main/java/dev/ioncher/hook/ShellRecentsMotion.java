package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.BackdropMotion;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.MotionOverlap;
import dev.ioncher.bridge.MotionBrake;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.WindowTrajectory;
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
    private final AnimationSettings settings;
    private final long openDuration;
    private final Choreographer clock;
    private final Handler owner = new Handler(Looper.myLooper());
    private Runnable endpointTimeout;
    private boolean homeEndpoint, completed;
    private long reopenDeadline;
    private static final long TAP_TIMEOUT_MS = 350, CLICK_TIMEOUT_MS = 180;
    private long tapDeadline, brakeStarted;
    private boolean brakePending, braking;
    private final Runnable brakeWake = this::wakeBrake;
    private synchronized void wakeBrake() {
        owner.removeCallbacks(brakeWake);
        if (!queued && !closed && !endpoint) { queued = true; clock.postFrameCallback(this); }
    }
    /** DOWN reserves the presented return before LauncherApps or a live-task claim can race HOME. */
    synchronized boolean homeTap(int action, long now) {
        if (closed || completed || catchRequested || (endpoint && !homeEndpoint) ||
            destination != Protocol.GESTURE_HOME) return false;
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            interruptHomeEndpoint();
            tapDeadline = now + TAP_TIMEOUT_MS;
            brakePending = !braking;
        } else if (action == android.view.MotionEvent.ACTION_UP) {
            if (tapDeadline == 0 || now >= tapDeadline) return false;
            tapDeadline = Math.min(tapDeadline, now + CLICK_TIMEOUT_MS);
        } else if (action == android.view.MotionEvent.ACTION_CANCEL) tapDeadline = 0;
        else return false;
        wakeBrake();
        return true;
    }
    private void resumeClose(long nanos) {
        owner.removeCallbacks(brakeWake);
        braking = brakePending = false; tapDeadline = 0;
        if (joining) {
            for (int i = 0; i < states.length; i++) if (!taskOpening[i]) {
                taskStarted[i] = nanos; taskDuration[i] = states[i].close(icons[i], 0, true);
            }
        } else {
            started = nanos; duration = 0; settling = true;
            for (int i = 0; i < states.length; i++) duration = Math.max(duration, states[i].close(icons[i], 0, true));
        }
    }
    private RecentsMotionState[] states;
    private float[][] icons;
    private int[] tasks;
    private RectF[] bounds;
    private float[] alpha, radius;
    private boolean joining;
    private volatile long launchDeadline;
    private int pendingLaunches;
    private int foreground = -1;
    private long[] taskStarted, taskDuration;
    private boolean[] taskOpening;
    private int launchCount;
    private int layerOrder;
    private int[] layers;
    int layer(int task) {
        for (int i = 0; i < tasks.length; i++) if (tasks[i] == task) return layers[i];
        return 0;
    }
    /** Keep rendering the old return, but don't commit HOME while a bounded launch arrives. */
    synchronized boolean awaitLaunch(long now) {
        if (now >= launchDeadline) pendingLaunches = 0;
        if (closed || completed || (endpoint && !homeEndpoint) || catchRequested || reopenRequested ||
            (!joining && destination != Protocol.GESTURE_HOME) || launchCount + pendingLaunches >= 8) return false;
        interruptHomeEndpoint();
        pendingLaunches++;
        launchDeadline = now + 750;
        // Different app: let the old close run in parallel if the new surface is slow.
        // Only the final commit waits for it, not the background/window frames.
        if (tapDeadline != 0) {
            tapDeadline = Math.min(tapDeadline, now + (long) (MotionBrake.SECONDS * 1000));
            wakeBrake();
        }
        return true;
    }
    synchronized void cancelLaunch() {
        if (pendingLaunches > 0) pendingLaunches--;
        if (pendingLaunches == 0) { launchDeadline = 0; tapDeadline = 0; wakeBrake(); }
    }
    synchronized boolean join(Bundle input, long nanos) {
        if (closed || endpoint || launchDeadline == 0 || android.os.SystemClock.uptimeMillis() > launchDeadline ||
            launchCount >= 8) return false;
        int task = input.getInt("taskId", -1);
        int existing = -1;
        for (int i = 0; i < tasks.length; i++) if (tasks[i] == task) existing = i;
        Rect source = input.getParcelable("bounds", Rect.class);
        Rect icon = input.getParcelable("icon", Rect.class);
        if (task < 0 || source == null || source.isEmpty() || icon == null || icon.isEmpty()) return false;
        if (existing < 0 && tasks.length >= 8) return false;
        nanos = Math.max(nanos, lastFrameNanos);
        if (braking || brakePending) resumeClose(nanos);
        generation++;
        if (pendingLaunches > 0) pendingLaunches--;
        if (pendingLaunches == 0) launchDeadline = 0;
        launchCount++;
        if (!joining) {
            taskStarted = new long[tasks.length]; taskDuration = new long[tasks.length];
            taskOpening = new boolean[tasks.length];
            for (int i = 0; i < states.length; i++) {
                // If HOME was only requested (no frame yet), start from the current pose.
                taskStarted[i] = settling ? started : nanos;
                taskDuration[i] = settling ? duration : states[i].close(icons[i], velocity);
            }
        } else if (foreground >= 0) {
            boolean wasOpening = taskOpening[foreground];
            taskOpening[foreground] = false;
            taskStarted[foreground] = nanos;
            taskDuration[foreground] = states[foreground].close(icons[foreground], 0, wasOpening);
        }
        float depth = (float) states[foreground >= 0 ? foreground : 0].pose[10];
        RecentsMotionState outgoing = states[foreground >= 0 ? foreground : 0];
        float fromBackdrop = outgoing.backdrop(), fromInset = outgoing.wallpaperInset();
        float backdropSpeed = outgoing.backdropSpeed(), insetSpeed = outgoing.wallpaperSpeed();
        if (existing >= 0) {
            foreground = existing;
            states[foreground].icon(rect(icon));
            states[foreground].reopen(fromBackdrop, fromInset, backdropSpeed, insetSpeed, true); taskOpening[foreground] = true;
            taskStarted[foreground] = nanos; taskDuration[foreground] = openDuration;
            layers[foreground] = ++layerOrder;
            joining = settling = true; reopening = false; destination = Protocol.GESTURE_CANCEL;
            clock.removeFrameCallback(this); queued = true; clock.postFrameCallback(this);
            return true;
        }
        int count = tasks.length + 1;
        states = java.util.Arrays.copyOf(states, count); icons = java.util.Arrays.copyOf(icons, count);
        tasks = java.util.Arrays.copyOf(tasks, count); bounds = java.util.Arrays.copyOf(bounds, count);
        alpha = java.util.Arrays.copyOf(alpha, count); radius = java.util.Arrays.copyOf(radius, count);
        taskStarted = java.util.Arrays.copyOf(taskStarted, count);
        taskDuration = java.util.Arrays.copyOf(taskDuration, count);
        taskOpening = java.util.Arrays.copyOf(taskOpening, count);
        layers = java.util.Arrays.copyOf(layers, count);
        foreground = count - 1; tasks[foreground] = task; bounds[foreground] = new RectF();
        icons[foreground] = rect(icon);
        states[foreground] = new RecentsMotionState(rect(source), new double[]{
            icon.left,0,icon.top,0,icon.right,0,icon.bottom,0,0,0,depth,0,
            Math.min(icon.width(),icon.height())*.22,0}, fromBackdrop, fromInset, settings);
        states[foreground].icon(icons[foreground]);
        states[foreground].reopen(fromBackdrop, fromInset, backdropSpeed, insetSpeed, false); taskOpening[foreground] = true;
        taskStarted[foreground] = nanos; taskDuration[foreground] = openDuration;
        layers[foreground] = ++layerOrder;
        joining = settling = true; reopening = false; destination = Protocol.GESTURE_CANCEL;
        clock.removeFrameCallback(this); queued = true; clock.postFrameCallback(this);
        return true;
    }
    synchronized void presentJoin() {
        if (closed || endpoint || !joining) return;
        clock.removeFrameCallback(this);
        doFrame(taskStarted[foreground]);
    }
    private float progress, velocity, horizontal;
    private int destination = Protocol.GESTURE_DRAG;
    private boolean queued, settling, reopening, presented;
    private volatile boolean closed, endpoint, catchRequested, reopenRequested;
    private long generation;
    synchronized boolean canCatch() { return launchDeadline == 0 && !closed && !endpoint && !catchRequested && !reopenRequested; }
    synchronized boolean openingTask() { return joining && foreground >= 0 && taskOpening[foreground]; }
    synchronized boolean requestCatch() {
        if (!canCatch()) return false;
        catchRequested = true; return true;
    }
    synchronized void catchGesture() {
        if (closed || endpoint) return;
        generation++;
        catchRequested = false;
        boolean wasReopening = reopening || braking;
        boolean wasBraking = braking || brakePending;
        if (wasBraking && joining) resumeClose(lastFrameNanos);
        braking = brakePending = false; tapDeadline = 0;
        owner.removeCallbacks(brakeWake);
        clock.removeFrameCallback(this); queued = false; settling = reopening = false; presented = false; duration = 0;
        if (joining) {
            states[foreground].rebase(taskOpening[foreground] || wasBraking);
            taskOpening[foreground] = false;
            taskStarted[foreground] = 0; taskDuration[foreground] = 0;
        } else for (RecentsMotionState state : states) state.rebase(wasReopening);
        progress = velocity = horizontal = 0; destination = Protocol.GESTURE_DRAG;
        queued = true; clock.postFrameCallback(this);
    }
    synchronized boolean requestReopen() {
        if (closed || completed || catchRequested || reopenRequested || launchDeadline != 0 ||
            (endpoint && !homeEndpoint) || destination != Protocol.GESTURE_HOME) return false;
        interruptHomeEndpoint();
        reopenDeadline = android.os.SystemClock.uptimeMillis() + 150;
        reopenRequested = true;
        if (braking) wakeBrake();
        return true;
    }
    private void interruptHomeEndpoint() {
        if (!endpoint) return;
        generation++;
        endpoint = false;
        if (endpointTimeout != null) owner.removeCallbacks(endpointTimeout);
        endpointTimeout = null;
        if (!queued) { queued = true; clock.postFrameCallback(this); }
    }
    private boolean waitingForLaunch() {
        long now = android.os.SystemClock.uptimeMillis();
        if (reopenRequested && now >= reopenDeadline) reopenRequested = false;
        if (launchDeadline != 0 && now >= launchDeadline) { launchDeadline = 0; pendingLaunches = 0; }
        return reopenRequested || launchDeadline != 0 || tapDeadline > now;
    }
    synchronized boolean reopening() { return reopening || reopenRequested; }
    synchronized void cancelReopenRequest() {
        if (!reopenRequested || closed || endpoint) return;
        reopenRequested = false;
        tapDeadline = 0;
        wakeBrake();
    }
    synchronized boolean reopen() {
        if (closed || endpoint || !reopenRequested || android.os.SystemClock.uptimeMillis() >= reopenDeadline) return false;
        generation++; reopenRequested = false;
        if (joining && (braking || brakePending)) resumeClose(lastFrameNanos);
        clock.removeFrameCallback(this); queued = false;
        braking = brakePending = false; tapDeadline = 0;
        settling = reopening = true; started = 0;
        destination = Protocol.GESTURE_CANCEL;
        if (joining) {
            states[foreground].reopen(); taskOpening[foreground] = true;
            taskStarted[foreground] = System.nanoTime(); taskDuration[foreground] = openDuration;
            layers[foreground] = ++layerOrder;
        } else for (RecentsMotionState state : states) state.reopen();
        queued = true; clock.postFrameCallback(this);
        return true;
    }
    private long started, duration, handoffStarted, lastFrameNanos;
    private final float incomingHomeDepth;
    private volatile float homeDepth;
    ShellRecentsMotion(List<Bundle> input, Output output) {
        this(input, 1f, BackdropMotion.CLOSE_INSET, 0f, 0f, output);
    }
    ShellRecentsMotion(List<Bundle> input, float initialBackdrop, float initialWallpaperInset,
                       float backdropSpeed, float insetSpeed, Output output) {
        this(input, initialBackdrop, initialWallpaperInset, backdropSpeed, insetSpeed, AnimationSettings.DEFAULT, output);
    }
    ShellRecentsMotion(List<Bundle> input, float initialBackdrop, float initialWallpaperInset,
                       float backdropSpeed, float insetSpeed, AnimationSettings settings, Output output) {
        this.output = output; clock = Choreographer.getInstance();
        this.settings = settings;
        openDuration = settings.duration(WindowTrajectory.OPEN_MILLIS);
        int count = input.size();
        states = new RecentsMotionState[count]; icons = new float[count][];
        tasks = new int[count]; bounds = new RectF[count]; alpha = new float[count]; radius = new float[count];
        layers = new int[count]; layerOrder = count;
        boolean inheritedHome = false;
        for (int i = 0; i < count; i++) {
            Bundle task = input.get(i); Rect source = task.getParcelable("bounds", Rect.class);
            if (source == null || source.isEmpty()) throw new IllegalArgumentException("Missing source");
            tasks[i] = task.getInt("taskId"); bounds[i] = new RectF();
            layers[i] = count - i;
            double[] inherited = task.getDoubleArray("motion");
            states[i] = new RecentsMotionState(rect(source), inherited, initialBackdrop, initialWallpaperInset, settings);
            if (inherited != null) {
                inheritedHome = true;
                states[i].adopt(backdropSpeed, insetSpeed);
            }
            Rect icon = task.getParcelable("icon", Rect.class);
            if (icon != null) icons[i] = rect(icon);
            else {
                float w = source.width() * .16f, h = source.height() * .16f;
                icons[i] = new float[]{source.exactCenterX()-w/2, source.bottom-h,
                    source.exactCenterX()+w/2, source.bottom};
            }
        }
        homeDepth = incomingHomeDepth = inheritedHome ? initialBackdrop : 0f;
    }
    private static float[] rect(Rect rect) { return new float[]{rect.left,rect.top,rect.right,rect.bottom}; }
    void update(float progress, int destination, float velocity, float horizontal) {
        if (closed || endpoint || settling) return;
        this.progress = progress; this.destination = destination; this.velocity = velocity; this.horizontal = horizontal;
        if (!queued) { queued = true; clock.postFrameCallback(this); }
    }
    /** A delivered input/target-ready sample need not wait for another vsync queue entry. */
    synchronized void input(float progress, int destination, float velocity, float horizontal) {
        if (closed || endpoint || settling) return;
        update(progress, destination, velocity, horizontal);
        // First pose and release respond now; ongoing MOVE still coalesces to vsync.
        if (!presented || destination != Protocol.GESTURE_DRAG) {
            clock.removeFrameCallback(this);
            doFrame(System.nanoTime());
        }
    }
    @Override public synchronized void doFrame(long nanos) {
        queued = false;
        if (closed || endpoint || catchRequested) return;
        nanos = Math.max(lastFrameNanos, nanos);
        lastFrameNanos = nanos;
        try {
            if (brakePending) {
                brakePending = false; braking = true; brakeStarted = nanos;
                for (RecentsMotionState state : states) state.brake();
            }
            if (braking) {
                waitingForLaunch(); // Expire an abandoned Binder claim before deciding to hold.
                long holdUntil = Math.max(tapDeadline, reopenRequested ? reopenDeadline : 0);
                if (holdUntil > android.os.SystemClock.uptimeMillis()) {
                    double seconds = (nanos - brakeStarted) / 1e9;
                    for (RecentsMotionState state : states) state.brakeFrame(seconds);
                    publish(null);
                    if (seconds < MotionBrake.SECONDS) wakeBrake();
                    else owner.postAtTime(brakeWake, holdUntil); // No repeated transactions at rest.
                    return;
                }
                resumeClose(nanos);
            }
            if (homeDepth > 0f) {
                if (handoffStarted == 0) handoffStarted = nanos;
                homeDepth = BackdropMotion.blend(incomingHomeDepth, 0f,
                    Math.max(0, (nanos - handoffStarted) / 1e9) / MotionOverlap.SECONDS);
            }
            if (joining) {
                if (taskStarted[foreground] == 0) {
                    if (destination != Protocol.GESTURE_HOME || !presented || !states[foreground].adopting())
                        states[foreground].drag(progress, horizontal, nanos);
                    if (destination == Protocol.GESTURE_HOME) {
                        taskStarted[foreground] = nanos;
                        taskDuration[foreground] = states[foreground].close(icons[foreground], velocity);
                    } else if (destination != Protocol.GESTURE_DRAG) {
                        publish(null);
                        takeover();
                        return;
                    }
                }
                boolean finished = true;
                for (int i = 0; i < states.length; i++) {
                    if (taskStarted[i] == 0) { finished = false; continue; }
                    double seconds = Math.max(0, (nanos - taskStarted[i]) / 1e9);
                    if (taskOpening[i]) states[i].reopenFrame(seconds); else states[i].closeFrame(seconds);
                    finished &= seconds * 1000 >= taskDuration[i];
                }
                if (finished && !waitingForLaunch())
                    endpoint(destination == Protocol.GESTURE_HOME);
                else {
                    publish(null); queued = true; clock.postFrameCallback(this);
                }
                return;
            }
            if (!settling) {
                for (RecentsMotionState state : states)
                    if (destination != Protocol.GESTURE_HOME || !presented || !state.adopting())
                        state.drag(progress, horizontal, nanos);
                if (destination != Protocol.GESTURE_DRAG && destination != Protocol.GESTURE_HOME) {
                    publish(null);
                    takeover();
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
                if (seconds >= (reopening ? openDuration : duration) / 1000.0) {
                    if (waitingForLaunch()) {
                        publish(null); queued = true; clock.postFrameCallback(this); return;
                    }
                    launchDeadline = 0;
                    endpoint(!reopening);
                    return;
                }
            }
            publish(null);
            if ((settling || adopting()) && !closed) { queued = true; clock.postFrameCallback(this); }
        } catch (RuntimeException failure) { close(); output.failed(); }
    }
    private boolean adopting() {
        for (RecentsMotionState state : states) if (state.adopting()) return true;
        return false;
    }
    private void takeover() {
        Bundle[] poses = new Bundle[states.length];
        for (int i = 0; i < states.length; i++) {
            poses[i] = new Bundle(); poses[i].putInt("taskId", tasks[i]);
            poses[i].putDoubleArray("motion", states[i].pose.clone());
        }
        closed = true;
        output.takeover(poses, progress, destination, velocity, horizontal);
    }
    private void endpoint(boolean home) {
        if (catchRequested || closed) return;
        endpoint = true; homeEndpoint = home;
        long token = generation;
        endpointTimeout = () -> finishEndpoint(token, home);
        owner.postDelayed(endpointTimeout, 120);
        publish(new IFrameCommit.Stub() {
            @Override public void committed(long id) { finishEndpoint(token, home); }
        });
    }
    private synchronized void finishEndpoint(long token, boolean home) {
        if (closed || completed || !endpoint || token != generation) return;
        completed = true;
        if (endpointTimeout != null) owner.removeCallbacks(endpointTimeout);
        endpointTimeout = null;
        output.complete(home);
    }
    float homeDepth() { return homeDepth; }
    float backdrop() { return states[foreground >= 0 ? foreground : 0].backdrop(); }
    float wallpaperInset() { return states[foreground >= 0 ? foreground : 0].wallpaperInset(); }
    private void publish(IFrameCommit commit) {
        for (int i = 0; i < states.length; i++) {
            double[] pose = states[i].pose;
            bounds[i].set((float)pose[0],(float)pose[2],(float)pose[4],(float)pose[6]);
            alpha[i] = (float)Math.max(0, Math.min(1, pose[8])); radius[i] = (float)Math.max(0, Math.min(4096, pose[12]));
        }
        presented = true;
        output.frame(tasks, bounds, alpha, radius,
            (float)Math.max(0, Math.min(1, states[foreground >= 0 ? foreground : 0].pose[10])), destination, commit);
    }
    synchronized void close() {
        closed = true; generation++;
        owner.removeCallbacks(brakeWake);
        if (endpointTimeout != null) owner.removeCallbacks(endpointTimeout);
        endpointTimeout = null;
        clock.removeFrameCallback(this); queued = false;
    }
}
