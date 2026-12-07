package dev.ioncher.launcher;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcel;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.launcher.motion.RecentsAnimation;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShellMotionUiTest {
    @Rule public ActivityTestRule<HomeActivity> activity=new ActivityTestRule<>(HomeActivity.class);
    private static void drainMotion(RecentsAnimation motion) throws Exception {
        var field=RecentsAnimation.class.getDeclaredField("animation");field.setAccessible(true);
        var drained=new CountDownLatch(1);((android.os.Handler)field.get(motion)).post(drained::countDown);
        assertTrue("Motion queue stalled",drained.await(1,TimeUnit.SECONDS));
    }
    @Test public void shellMotionDoesNotSendCompetingFramesAndEndedSessionCannotPublishLateUi() throws Exception {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var surface=new AtomicReference<SurfaceView>();
        var animator=new AtomicReference<RecentsAnimation>();
        var shown=new AtomicInteger();var frames=new AtomicInteger();
        var firstLauncherFrame=new AtomicReference<RectF>();var firstFrame=new CountDownLatch(1);
        var mainBusy=new CountDownLatch(1);var releaseMain=new CountDownLatch(1);
        var host=new RecentsAnimation.Host(){
            @Override public void show(List<Bundle> tasks,kotlin.jvm.functions.Function1<? super Integer,kotlin.Unit> choose,kotlin.jvm.functions.Function0<kotlin.Unit> home){shown.incrementAndGet();}
            @Override public Rect cardBounds(int id){return new Rect(130,280,950,1680);}
            @Override public void progress(float value){}
            @Override public void hide(){}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback){}
            @Override public void input(MotionEvent event){}
            @Override public void returningHome(){}
        };
        var commands=new IRecentsSession.Stub(){
            @Override public void frame(long id,int[] ids,RectF[] b,float[] a,float[] r,float d,int target,IFrameCommit commit){
                frames.incrementAndGet();
                if(firstLauncherFrame.compareAndSet(null,new RectF(b[0])))firstFrame.countDown();
            }
            @Override public void finish(long id,boolean home){}
            @Override public void launchTask(long id,int task){}
        };
        instrumentation.runOnMainSync(()->{
            var view=new SurfaceView(activity.getActivity());surface.set(view);
            ((FrameLayout)activity.getActivity().findViewById(android.R.id.content)).addView(view,new FrameLayout.LayoutParams(2,2));
            RecentsAnimation.Companion.setHost(host);
        });
        instrumentation.waitForIdleSync();
        var motion=new RecentsAnimation(()->kotlin.Unit.INSTANCE);animator.set(motion);
        Parcel parcel=Parcel.obtain();SurfaceControl copy;
        try{surface.get().getSurfaceControl().writeToParcel(parcel,0);parcel.setDataPosition(0);copy=SurfaceControl.CREATOR.createFromParcel(parcel);}
        finally{parcel.recycle();}
        Bundle task=new Bundle();task.putInt("taskId",42);task.putString("package","test.app");
        task.putParcelable("bounds",new Rect(0,0,1080,1920));task.putParcelable("leash",copy);task.putBoolean("shellMotion",true);
        try{
            motion.start(900,new Bundle[]{task},commands);motion.progress(900,.4f,Protocol.GESTURE_DRAG,2,0);
            instrumentation.waitForIdleSync();
            Thread.sleep(60);
            assertEquals("Launcher competed with Shell's surface writer",0,frames.get());
            Bundle pose=new Bundle();pose.putInt("taskId",42);
            pose.putDoubleArray("motion",new double[]{250,-200,400,-300,830,200,1430,300,1,0,.4,0,24,0});
            motion.takeover(900,new Bundle[]{pose},.4f,Protocol.GESTURE_RECENTS,0,0);
            assertTrue("Shell did not hand geometry to overview",firstFrame.await(1,TimeUnit.SECONDS));
            assertEquals("First overview frame jumped from Shell pose",new RectF(250,400,830,1430),firstLauncherFrame.get());
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                mainBusy.countDown();try{releaseMain.await(1,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            });
            assertTrue(mainBusy.await(1,TimeUnit.SECONDS));
            Parcel p=Parcel.obtain();SurfaceControl next;
            try{surface.get().getSurfaceControl().writeToParcel(p,0);p.setDataPosition(0);next=SurfaceControl.CREATOR.createFromParcel(p);}finally{p.recycle();}
            Bundle second=new Bundle(task);second.putParcelable("leash",next);
            // An older session's end must not erase an early handoff for its successor.
            motion.start(901,new Bundle[]{second},commands);
            motion.takeover(901,new Bundle[]{pose},.4f,Protocol.GESTURE_RECENTS,0,0);
            drainMotion(motion);
            motion.ended(900);drainMotion(motion);
            firstLauncherFrame.set(null);
            releaseMain.countDown();instrumentation.waitForIdleSync();
            drainMotion(motion);
            assertEquals("Old completion erased the new Shell handoff",new RectF(250,400,830,1430),firstLauncherFrame.get());
            motion.ended(901);drainMotion(motion);instrumentation.waitForIdleSync();
            int before=shown.get();
            var secondBusy=new CountDownLatch(1);var secondRelease=new CountDownLatch(1);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                secondBusy.countDown();try{secondRelease.await(1,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            });
            try {
                assertTrue(secondBusy.await(1,TimeUnit.SECONDS));
                Parcel q=Parcel.obtain();SurfaceControl last;
                try{surface.get().getSurfaceControl().writeToParcel(q,0);q.setDataPosition(0);last=SurfaceControl.CREATOR.createFromParcel(q);}finally{q.recycle();}
                Bundle third=new Bundle(task);third.putParcelable("leash",last);
                motion.start(902,new Bundle[]{third},commands);motion.ended(902);
            } finally {secondRelease.countDown();}
            instrumentation.waitForIdleSync();
            assertEquals("Finished Shell gesture showed recents after UI unblocked",before,shown.get());
        }finally{
            releaseMain.countDown();motion.destroy();
            instrumentation.runOnMainSync(()->{RecentsAnimation.Companion.setHost(null);((FrameLayout)activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get());});
            instrumentation.waitForIdleSync();
        }
    }
}
