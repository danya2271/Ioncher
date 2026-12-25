package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.PictureInPictureParams;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ForegroundTasksTest {
    public static class Window {
        int mode,type;
        public int getWindowingMode(){return mode;}
        public int getActivityType(){return type;}
    }
    public static class Configuration { public Window windowConfiguration=new Window(); }
    public static class Task extends ActivityManager.RunningTaskInfo {
        public int userId,displayId;
        public boolean isFocused,isVisible;
        public Configuration configuration=new Configuration();
        public ActivityInfo topActivityInfo;
        public PictureInPictureParams pictureInPictureParams;
    }
    private ActivityManager.RunningTaskInfo task(int id,int mode,int type,String app,boolean focused) throws Exception {
        var task=new Task();task.taskId=id;
        task.topActivity=new ComponentName(app,app+".Main");task.baseActivity=task.topActivity;
        task.userId=task.displayId=0;task.isFocused=focused;task.isVisible=true;
        task.configuration.windowConfiguration.mode=mode;
        task.configuration.windowConfiguration.type=type;
        task.topActivityInfo=new ActivityInfo();
        return task;
    }
    @Test public void pinnedOverlayNeverReplacesFullscreenAppOrHomeGestureOwner() throws Exception {
        var pip=task(90,2,1,"test.video",true);
        var app=task(10,1,1,"test.chat",true);
        assertSame(app,ForegroundTasks.select(List.of(pip,app)));
        var home=task(20,1,2,"dev.ioncher.launcher",true);
        assertSame(home,ForegroundTasks.select(List.of(pip,home,app)));
        assertTrue(ForegroundTasks.isHome(ForegroundTasks.select(List.of(pip,home))));
        assertNull(ForegroundTasks.select(List.of(pip)));
    }
    @Test public void unsupportedFocusedWindowUserDisplayAndSaturatedInventoryFailOpen() throws Exception {
        var split=task(90,6,1,"test.split",true);
        var app=task(10,1,1,"test.chat",false);
        assertNull(ForegroundTasks.select(List.of(split,app)));
        PrivateAccess.field(app.getClass(),"displayId").setInt(app,1);
        assertNull(ForegroundTasks.select(List.of(app)));
        PrivateAccess.field(app.getClass(),"displayId").setInt(app,0);
        PrivateAccess.field(app.getClass(),"userId").setInt(app,10);
        assertNull(ForegroundTasks.select(List.of(app)));
        assertNull(ForegroundTasks.select(java.util.Collections.nCopies(32,app)));
    }
    @Test public void cappedInventoryStillHasAnAuthoritativeFocusedTask() throws Exception {
        var focused = task(90, 1, 1, "test.settings", true);
        var other = task(10, 1, 1, "test.chat", false);
        var inventory = new java.util.ArrayList<ActivityManager.RunningTaskInfo>(
            java.util.Collections.nCopies(32, other));
        inventory.set(2, task(20, 2, 1, "test.pip", true));
        inventory.set(4, focused);
        assertSame(focused, ForegroundTasks.select(inventory));
        inventory.add(other);
        assertNull(ForegroundTasks.select(inventory));
    }
    @Test public void unknownActivityOrTaskDoesNotJoinLaunch() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var info=new ActivityInfo();info.flags=0;
        assertFalse(PipTaskPolicy.supports(info));
        info.flags=0x400000;assertTrue(PipTaskPolicy.supports(info));
        var unknown=(Task)task(90,1,1,"not.installed.app",true);
        unknown.topActivityInfo=null;
        assertTrue(PipTaskPolicy.avoidLaunchJoin(context,unknown));
        assertTrue(PipTaskPolicy.avoidLaunchJoin(context,null));
    }
    static Task pipTask(boolean configured, boolean autoEnter) {
        Task task=new Task();task.taskId=90;
        task.topActivity=new ComponentName("not.installed.pip","not.installed.pip.Video");
        task.baseActivity=task.topActivity;
        task.configuration.windowConfiguration.mode=1;
        task.configuration.windowConfiguration.type=1;
        task.topActivityInfo=new ActivityInfo();task.topActivityInfo.flags=0x400000;
        task.isFocused=task.isVisible=true;
        if(configured)task.pictureInPictureParams=new PictureInPictureParams.Builder()
            .setAspectRatio(new android.util.Rational(16,9)).setAutoEnterEnabled(autoEnter).build();
        return task;
    }
    @Test public void configuredParamsConservativelyBlockOnlyLaunchJoin() {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(PipTaskPolicy.avoidLaunchJoin(context,pipTask(false,false)));
        assertTrue(PipTaskPolicy.avoidLaunchJoin(context,pipTask(true,true)));
        assertTrue("Do not merge a legacy PiP-capable opening into an unrelated return",
            PipTaskPolicy.avoidLaunchJoin(context,pipTask(true,false)));
        Task pinned=pipTask(false,false);pinned.configuration.windowConfiguration.mode=2;
        assertTrue(PipTaskPolicy.avoidLaunchJoin(context,pinned));
    }
    private static final class RemoteTarget {
        private final boolean allowEnterPip;
        RemoteTarget(boolean allowed) { allowEnterPip = allowed; }
    }
    @Test public void onlyAllowedAutoEnterUsesThePipHomeHandoff() {
        var allowed = new RemoteTarget(true);
        assertTrue(PipTaskPolicy.autoEnterOnHome(allowed,pipTask(true,true)));
        assertFalse(PipTaskPolicy.autoEnterOnHome(new RemoteTarget(false),pipTask(true,true)));
        assertFalse(PipTaskPolicy.autoEnterOnHome(allowed,pipTask(true,false)));
        assertFalse(PipTaskPolicy.autoEnterOnHome(allowed,pipTask(false,false)));
        assertFalse(PipTaskPolicy.autoEnterOnHome(new Object(),pipTask(true,true)));
        assertFalse(PipTaskPolicy.autoEnterOnHome(allowed,null));
    }
    @Test public void collectedFullscreenCloseIsNotVetoedBySavedVideoParams() {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        for (boolean auto : new boolean[]{false,true}) {
            Task configured=pipTask(true,auto);
            assertTrue("Configured PiP opening must keep its own transition", PipTaskPolicy.avoidLaunchJoin(context,configured));
            assertTrue("Collected fullscreen close incorrectly treated as PiP entry", PipTaskPolicy.fullscreenTransition(configured));
            configured.configuration.windowConfiguration.mode=2;
            assertFalse("Actual pinned PiP was claimed",PipTaskPolicy.fullscreenTransition(configured));
            configured.configuration.windowConfiguration.mode=6;
            assertFalse("Split screen was claimed",PipTaskPolicy.fullscreenTransition(configured));
        }
        assertFalse(PipTaskPolicy.fullscreenTransition(null));
    }
    @Test public void fullscreenWindowModeDoesNotDependOnThePipManifestFlag() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var fullscreen=pipTask(false,false);
        assertTrue(PipTaskPolicy.supports(fullscreen.topActivityInfo));
        assertFalse(PipTaskPolicy.avoidLaunchJoin(context,fullscreen));
        // Transition admission is driven by the current window mode, not the manifest bit.
        assertTrue(PipTaskPolicy.isFullscreenWindowingMode(1));
        assertFalse(PipTaskPolicy.isFullscreenWindowingMode(2));
        assertFalse(PipTaskPolicy.isFullscreenWindowingMode(6));
        // Actual pinned/split windows are rejected by the fullscreen admission gate,
        // regardless of which fullscreen activity is behind them.
        assertNull(ForegroundTasks.select(List.of(task(90,2,1,"test.video",true))));
    }
}
