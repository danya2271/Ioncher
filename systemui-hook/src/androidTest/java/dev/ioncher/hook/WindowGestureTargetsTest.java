package dev.ioncher.hook;

import android.content.ComponentName;
import android.view.SurfaceControl;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WindowGestureTargetsTest {
    public static final class Target extends WindowPipTransitionTest.Change {
        SurfaceControl leash;
        int endRotation;
        Target(ForegroundTasksTest.Task task, int mode, SurfaceControl leash) {
            super(task, mode);
            this.leash = leash;
        }
        @Override public SurfaceControl getLeash() { return leash; }
        @Override public int getEndRotation() { return endRotation; }
    }
    public static final class Transition extends WindowPipTransitionTest.Info {
        int flags = 1 << 7;
        @Override public int getFlags() { return flags; }
    }
    private static ForegroundTasksTest.Task task(int id, String app, int type) {
        var task = new ForegroundTasksTest.Task();
        task.taskId = id;
        task.baseActivity = task.topActivity = new ComponentName(app, app + ".Main");
        task.configuration.windowConfiguration.mode = 1;
        task.configuration.windowConfiguration.type = type;
        return task;
    }
    @Test public void onlyTheSameFullscreenAppAndHomeCanAdoptTheOpeningFrame() {
        var app = new SurfaceControl.Builder().setName("Opening target fixture").build();
        var home = new SurfaceControl.Builder().setName("Home target fixture").build();
        try {
            var transition = new Transition();
            var video = task(42, "dev.example.app", 1);
            var closing = new Target(video, 4, app);
            var opening = new Target(task(7, "dev.ioncher.launcher", 2), 3, home);
            transition.changes.add(closing);
            transition.changes.add(opening);
            assertTrue(HomeTransitionController.matchesGesture(transition, 42, app, home));
            assertFalse(HomeTransitionController.matchesGesture(transition, 73, app, home));
            assertFalse(HomeTransitionController.matchesGesture(transition, 42, app, app));
            closing.endRotation = 1;
            assertFalse(HomeTransitionController.matchesGesture(transition, 42, app, home));
            closing.endRotation = 0;
            video.configuration.windowConfiguration.mode = 2;
            assertFalse(HomeTransitionController.matchesGesture(transition, 42, app, home));
            video.configuration.windowConfiguration.mode = 1;
            transition.flags |= 1 << 6;
            assertFalse(HomeTransitionController.matchesGesture(transition, 42, app, home));
        } finally { app.release(); home.release(); }
    }
}
