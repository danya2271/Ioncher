package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise the real candidate parser up to surface acquisition, without sharing capabilities. */
@RunWith(AndroidJUnit4.class)
public class WindowPipTransitionTest {
    public static class Root {
        public int getDisplayId(){return 0;}
        public Point getOffset(){return new Point();}
        public Object getLeash(){throw new AssertionError("Root surface should not be read in fixture");}
    }
    public static class Change {
        ActivityManager.RunningTaskInfo task;
        int mode;
        boolean independent=true;
        Change(ActivityManager.RunningTaskInfo task,int mode){this.task=task;this.mode=mode;}
        public int getFlags(){return 0;}
        public int getStartRotation(){return 0;}
        public int getEndRotation(){return 0;}
        public Object getParent(){return null;}
        public ActivityManager.RunningTaskInfo getTaskInfo(){return task;}
        public int getMode(){return mode;}
        public Rect getStartAbsBounds(){return new Rect(0,0,1080,1920);}
        public Rect getEndAbsBounds(){return getStartAbsBounds();}
        public Object getLeash(){throw new SurfaceReached();}
    }
    private static class SurfaceReached extends RuntimeException {}
    public static class Info {
        int type=4;
        List<Change> changes=new ArrayList<>();
        public int getType(){return type;}
        public int getFlags(){return 0;}
        public int getRootCount(){return 1;}
        public Root getRoot(int index){return new Root();}
        public List<Change> getChanges(){return changes;}
        public static boolean isIndependent(Change change,Info info){return change.independent;}
    }
    private Info close(boolean auto) {
        var info=new Info();
        var home=new ForegroundTasksTest.Task();home.taskId=10;
        home.baseActivity=home.topActivity=new ComponentName("dev.ioncher.launcher","dev.ioncher.launcher.HomeActivity");
        home.configuration.windowConfiguration.mode=1;home.configuration.windowConfiguration.type=2;
        info.changes.add(new Change(ForegroundTasksTest.pipTask(true,auto),4));
        info.changes.add(new Change(home,3));return info;
    }
    private Object candidate(Info info) throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var main=new Handler(Looper.getMainLooper());
        var controller=new HomeTransitionController(context,main,new BridgeClient(context,main,main,"parser fixture"));
        controller.setHomeTargets(new String[]{"not.installed.pip/.Video"},new Rect[]{new Rect(80,100,180,200)});
        var owned=Class.forName(HomeTransitionController.class.getName()+"$Owned");
        var parser=HomeTransitionController.class.getDeclaredMethod("candidate",Object.class,owned);parser.setAccessible(true);
        try{return parser.invoke(controller,info,null);}
        catch(InvocationTargetException error){
            Throwable cause=error;
            while(cause!=null){if(cause instanceof SurfaceReached)throw (SurfaceReached)cause;cause=cause.getCause();}
            throw error;
        }
    }
    @Test public void savedManualAndAutoPipArgsDoNotRejectAnOrdinaryCollectedClose() throws Exception {
        for(boolean auto:new boolean[]{false,true}){
            assertThrows("Fullscreen close did not reach surface validation",SurfaceReached.class,()->candidate(close(auto)));
            var finish=close(auto);finish.type=2;finish.changes.get(0).mode=2;
            assertThrows("Activity CLOSE did not reach surface validation",SurfaceReached.class,()->candidate(finish));
        }
    }
    @Test public void pinnedAndChangeTransitionsNeverReachSurfaceAcquisition() throws Exception {
        var pinned=close(true);
        ((ForegroundTasksTest.Task)pinned.changes.get(0).task).configuration.windowConfiguration.mode=2;
        assertNull(candidate(pinned));
        var change=close(true);change.changes.get(0).mode=6;
        assertNull(candidate(change));
        var nested=close(true);
        var overlay=new Change(ForegroundTasksTest.pipTask(true,true),6);overlay.independent=false;
        ((ForegroundTasksTest.Task)overlay.task).configuration.windowConfiguration.mode=2;
        nested.changes.add(overlay);
        assertNull("Non-independent pinned child was ignored",candidate(nested));
    }
}
