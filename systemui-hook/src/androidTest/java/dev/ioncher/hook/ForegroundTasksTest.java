package dev.ioncher.hook;

import android.app.ActivityManager;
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
    }
    private ActivityManager.RunningTaskInfo task(int id,int mode,int type,String app,boolean focused) throws Exception {
        var task=new Task();task.taskId=id;
        task.topActivity=new ComponentName(app,app+".Main");task.baseActivity=task.topActivity;
        task.userId=task.displayId=0;task.isFocused=focused;task.isVisible=true;
        task.configuration.windowConfiguration.mode=mode;
        task.configuration.windowConfiguration.type=type;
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
    @Test public void pipDeclarationAndUnknownActivityRetainPlatformHome() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var info=new ActivityInfo();info.flags=0;
        assertFalse(PipTaskPolicy.supports(info));
        info.flags=0x400000;assertTrue(PipTaskPolicy.supports(info));
        assertTrue(PipTaskPolicy.platformHome(context,task(90,1,1,"not.installed.app",true)));
        assertTrue(PipTaskPolicy.platformHome(context,null));
    }
    @Test public void fullscreenOpeningDoesNotUseThePipHomeExclusion() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var fullscreen=task(90,1,1,"not.installed.app",true);
        assertFalse(PipTaskPolicy.retainFullscreenForPlatform(true,true));
        assertTrue(PipTaskPolicy.retainFullscreenForPlatform(true,false));
        assertFalse(PipTaskPolicy.retainFullscreenForPlatform(false,true));
        assertFalse(PipTaskPolicy.retainFullscreenForPlatform(false,false));
        assertFalse(PipTaskPolicy.retainFullscreenForPlatform(PipTaskPolicy.platformHome(context,fullscreen),true));
        // Actual pinned/split windows are rejected by the fullscreen admission gate,
        // regardless of which fullscreen activity is behind them.
        assertNull(ForegroundTasks.select(List.of(task(90,2,1,"test.video",true))));
    }
}
