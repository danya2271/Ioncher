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
import dev.ioncher.bridge.IHistorySession;
import dev.ioncher.bridge.ITaskThumbnail;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.launcher.motion.RecentsAnimation;
import dev.ioncher.launcher.motion.HistoryAnimation;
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
        var shown=new AtomicInteger();var frames=new AtomicInteger();var inputs=new AtomicInteger();var homes=new AtomicInteger();
        var finishes=new AtomicInteger();var expandedFrame=new CountDownLatch(1);
        var firstLauncherFrame=new AtomicReference<RectF>();var firstFrame=new CountDownLatch(1);
        var mainBusy=new CountDownLatch(1);var releaseMain=new CountDownLatch(1);
        var inventory=new AtomicReference<List<Bundle>>();
        var selection=new AtomicReference<kotlin.jvm.functions.Function1<? super Integer,kotlin.Unit>>();
        var historySelected=new AtomicInteger(-1);var requestedThumbnail=new AtomicInteger(-1);
        var host=new HistoryAnimation.Host(){
            @Override public void show(List<Bundle> tasks,kotlin.jvm.functions.Function1<? super Integer,kotlin.Unit> choose,kotlin.jvm.functions.Function0<kotlin.Unit> home){shown.incrementAndGet();}
            @Override public Rect cardBounds(int id){return new Rect(130,280,950,1680);}
            @Override public void progress(float value){}
            @Override public void hide(){}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback){}
            @Override public void input(MotionEvent event){inputs.incrementAndGet();}
            @Override public void returningHome(){homes.incrementAndGet();}
            @Override public void showHistory(List<Bundle> tasks,kotlin.jvm.functions.Function1<? super Integer,kotlin.Unit> choose,
                    kotlin.jvm.functions.Function1<? super Integer,kotlin.Unit> dismiss,kotlin.jvm.functions.Function0<kotlin.Unit> home,
                    kotlin.jvm.functions.Function1<? super List<Integer>,kotlin.Unit> visible){
                inventory.set(tasks);selection.set(choose);visible.invoke(List.of(43));
            }
            @Override public void thumbnail(int id,android.graphics.Bitmap image){}
            @Override public void removeTask(int id){}
        };
        var commands=new IRecentsSession.Stub(){
                    @Override public void overviewSettled(long id) {}
            @Override public void frame(long id,int[] ids,RectF[] b,float[] a,float[] r,float d,int target,float overviewTravel,float overviewBlend,IFrameCommit commit){
                frames.incrementAndGet();
                if(ids.length==2) expandedFrame.countDown();
                if(firstLauncherFrame.compareAndSet(null,new RectF(b[0])))firstFrame.countDown();
            }
            @Override public void finish(long id,boolean home){finishes.incrementAndGet();}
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
            var previousTap = RecentsAnimation.Companion.getHomeTileTap();
            var launched = new AtomicInteger();
            try {
                instrumentation.runOnMainSync(() -> RecentsAnimation.Companion.setHomeTileTap((component, x, y) -> {
                    assertEquals("test.app/.Main", component); launched.incrementAndGet(); return kotlin.Unit.INSTANCE;
                }));
                long tap = android.os.SystemClock.uptimeMillis();
                motion.homeTap(901, "test.app/.Main", 500, 1000, tap); // Stale session.
                motion.homeTap(900, "test.app/.Main", 500, 1000, tap); // No HOME panel frame yet.
                motion.homeTap(900, "test.app/.Main", 500, 1000, tap); // Duplicate delivery.
                instrumentation.waitForIdleSync();
                assertEquals(1, launched.get());
            } finally {
                instrumentation.runOnMainSync(() -> RecentsAnimation.Companion.setHomeTileTap(previousTap));
            }
            motion.progress(900,.4f,Protocol.GESTURE_HOME,2,0);
            Thread.sleep(60);drainMotion(motion);instrumentation.waitForIdleSync();
            assertTrue("Shell HOME state did not release overview interception",homes.get()>0);
            long inputTime=android.os.SystemClock.uptimeMillis();
            motion.overviewInput(900,MotionEvent.ACTION_DOWN,500,1000,inputTime,inputTime);
            motion.overviewInput(900,MotionEvent.ACTION_UP,500,1000,inputTime,inputTime+40);
            drainMotion(motion);instrumentation.waitForIdleSync();
            assertEquals("Shell HOME state discarded next workspace tap",2,inputs.get());
            int beforeInput=inputs.get();
            motion.depth(900,.7f,true);drainMotion(motion);instrumentation.waitForIdleSync();
            long joinedTime=android.os.SystemClock.uptimeMillis();
            motion.overviewInput(900,MotionEvent.ACTION_DOWN,500,1000,joinedTime,joinedTime);
            motion.overviewInput(900,MotionEvent.ACTION_UP,500,1000,joinedTime,joinedTime+40);
            drainMotion(motion);instrumentation.waitForIdleSync();
            assertEquals("Joined launch blocked another workspace tap",beforeInput+2,inputs.get());
            Bundle liveMetadata=new Bundle();liveMetadata.putInt("taskId",42);liveMetadata.putString("package","test.app");
            liveMetadata.putParcelable("bounds",new Rect(0,0,1080,1920));liveMetadata.putBoolean("live",true);
            Bundle older=new Bundle(liveMetadata);older.putInt("taskId",43);older.remove("live");
            var historyCommands=new IHistorySession.Stub(){
                @Override public void finish(long id){}
                @Override public void launchTask(long id,int task,Rect card,float radius){historySelected.set(task);}
                @Override public void dismissTask(long id,int task){}
                @Override public void requestThumbnail(long id,int task,ITaskThumbnail callback){requestedThumbnail.set(task);}
            };
            motion.catalogue(900,new Bundle[]{liveMetadata,older},historyCommands);
            instrumentation.waitForIdleSync();drainMotion(motion);instrumentation.waitForIdleSync();
            assertEquals("App overview omitted older tasks",2,inventory.get().size());
            assertTrue(inventory.get().stream().noneMatch(t->t.containsKey("leash")));
            assertEquals(43,requestedThumbnail.get());
            instrumentation.runOnMainSync(()->selection.get().invoke(43));drainMotion(motion);
            assertEquals("Snapshot-only card was treated as a missing live window",43,historySelected.get());
            inventory.set(null);
            motion.catalogue(899,new Bundle[]{older},historyCommands);
            instrumentation.waitForIdleSync();assertNull("Stale inventory replaced active overview",inventory.get());
            Bundle pose=new Bundle();pose.putInt("taskId",42);
            pose.putDoubleArray("motion",new double[]{250,-200,400,-300,830,200,1430,300,1,0,.4,0,24,0});
            motion.takeover(900,new Bundle[]{pose},.4f,Protocol.GESTURE_RECENTS,0,0);
            assertTrue("Shell did not hand geometry to overview",firstFrame.await(1,TimeUnit.SECONDS));
            assertEquals("First overview frame jumped from Shell pose",new RectF(250,400,830,1430),firstLauncherFrame.get());
            var refreshBusy=new CountDownLatch(1);var refreshRelease=new CountDownLatch(1);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                refreshBusy.countDown();try{refreshRelease.await(1,TimeUnit.SECONDS);}
                catch(InterruptedException e){Thread.currentThread().interrupt();}
            });
            try{
                assertTrue(refreshBusy.await(1,TimeUnit.SECONDS));
                Bundle[] refresh=new Bundle[2];
                for(int i=0;i<2;i++){
                    Parcel copyParcel=Parcel.obtain();SurfaceControl refreshed;
                    try{surface.get().getSurfaceControl().writeToParcel(copyParcel,0);copyParcel.setDataPosition(0);
                        refreshed=SurfaceControl.CREATOR.createFromParcel(copyParcel);}finally{copyParcel.recycle();}
                    refresh[i]=new Bundle(task);refresh[i].putInt("taskId",42+i);refresh[i].putParcelable("leash",refreshed);
                }
                Bundle extraPose=new Bundle(pose);extraPose.putInt("taskId",43);
                int finishCount=finishes.get();
                motion.start(900,refresh,commands);
                motion.takeover(900,new Bundle[]{pose,extraPose},.4f,Protocol.GESTURE_RECENTS,0,0);
                drainMotion(motion);
                assertEquals("Early refresh finished old live inventory",finishCount,finishes.get());
                refreshRelease.countDown();instrumentation.waitForIdleSync();drainMotion(motion);
                assertTrue("Same-session refresh lost the expanded handoff",expandedFrame.await(1,TimeUnit.SECONDS));
                assertEquals("Refresh finished its own Shell session",finishCount,finishes.get());
            }finally{refreshRelease.countDown();}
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
    @Test public void settledAppOverviewHandsTheSamePanelToHistoryWithoutReplayingEntry() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var panel = new AtomicReference<dev.ioncher.launcher.ui.RecentsPanel>();
        var previousHost = RecentsAnimation.Companion.getHost();
        var previousBackdrop = HistoryAnimation.Companion.getBackdrop();
        var previousOverviewBackdrop = RecentsAnimation.Companion.getOverviewBackdrop();
        var submitted = new CountDownLatch(1);
        var faded = new CountDownLatch(1);
        var endpoint = new AtomicReference<IFrameCommit>();
        var finalPose = new AtomicReference<RectF>();
        var finalRadius = new AtomicReference<Float>();
        var movingFrames = new AtomicInteger();
        var adopted = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        var completions = new AtomicInteger();
        var handles = new AtomicInteger();
        var motion = new RecentsAnimation(() -> kotlin.Unit.INSTANCE);
        var history = new HistoryAnimation(() -> kotlin.Unit.INSTANCE);
        var commands = new IRecentsSession.Stub() {
            @Override public void frame(long id, int[] ids, RectF[] bounds, float[] alpha, float[] radius,
                                        float depth, int target, float overviewTravel, float overviewBlend, IFrameCommit commit) {
                if (target != Protocol.GESTURE_RECENTS) return;
                try {
                    assertEquals(1f - overviewBlend, alpha[0], .0001f);
                    if (depth < 1f) {
                        assertEquals("Never fade a moving live window", 0f, overviewBlend, 0f);
                        assertNull(commit);
                        movingFrames.incrementAndGet();
                    } else if (overviewBlend == 0f) {
                        finalPose.set(new RectF(bounds[0]));
                        finalRadius.set(radius[0]);
                    } else {
                        assertEquals("Blend uses the aligned pose", finalPose.get(), bounds[0]);
                        assertEquals(finalRadius.get(), radius[0], 0f);
                    }
                    if (commit != null) {
                        assertEquals(1f, overviewBlend, 0f);
                        handles.incrementAndGet();
                        endpoint.set(commit);
                        submitted.countDown();
                    }
                } catch (Throwable error) { failure.set(error); submitted.countDown(); }
            }
            @Override public void overviewSettled(long id) { completions.incrementAndGet(); faded.countDown(); }
            @Override public void finish(long id, boolean home) { failure.set(new AssertionError("Live session finished twice")); }
            @Override public void launchTask(long id, int task) { fail("Unexpected task launch"); }
        };
        var catalogue = new IHistorySession.Stub() {
            @Override public void finish(long id) {}
            @Override public void dismissTask(long id, int task) {}
            @Override public void launchTask(long id, int task, android.graphics.Rect card, float radius) {}
            @Override public void requestThumbnail(long id, int task, ITaskThumbnail callback) {}
        };
        var meta = new Bundle();
        meta.putInt("taskId", 42); meta.putString("package", "test.app");
        meta.putParcelable("bounds", new Rect(0,0,1080,1920));
        var live = new Bundle(meta);
        live.putBoolean("shellMotion", true);
        live.putParcelable("leash", new SurfaceControl.Builder().setName("Test overview task").build());
        try {
            instrumentation.runOnMainSync(() -> {
                var view = new dev.ioncher.launcher.ui.RecentsPanel(activity.getActivity());
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                    .addView(view, new FrameLayout.LayoutParams(-1, -1));
                panel.set(view);
                RecentsAnimation.Companion.setHost(view);
                HistoryAnimation.Companion.setBackdrop(null);
                RecentsAnimation.Companion.setOverviewBackdrop(null);
            });
            motion.start(903, new Bundle[]{live}, commands);
            var preview = new Bundle(meta); preview.putBoolean("live", true);
            motion.catalogue(903, new Bundle[]{preview}, catalogue);
            var pose = new Bundle(); pose.putInt("taskId", 42);
            pose.putDoubleArray("motion", new double[]{250,0,400,0,830,0,1430,0,1,0,.4,0,24,0});
            motion.takeover(903, new Bundle[]{pose}, .4f, Protocol.GESTURE_RECENTS, 0, 0);
            assertTrue("No final overview surface frame", submitted.await(2, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError(failure.get());
            assertTrue(movingFrames.get() > 0);
            assertEquals("Shell must wait for the compositor", 1, faded.getCount());
            endpoint.get().committed(903);
            endpoint.get().committed(903);
            assertTrue("Commit did not release the live session", faded.await(1, TimeUnit.SECONDS));
            instrumentation.runOnMainSync(() -> {
                var before = panel.get().cardBounds(42);
                assertEquals(new RectF(before), finalPose.get());
                assertEquals(panel.get().cardRadius(42), finalRadius.get());
                motion.continueAsHistory(903, () -> {
                    try {
                        history.show(11, new Bundle[]{meta}, catalogue, true);
                        assertEquals(before, panel.get().cardBounds(42));
                        assertEquals(1f, panel.get().getAlpha(), 0f);
                    } catch (Throwable error) { failure.set(error); }
                    finally { adopted.countDown(); }
                    return kotlin.Unit.INSTANCE;
                }, () -> {
                    failure.set(new AssertionError("The settled panel was not adopted"));
                    adopted.countDown(); return kotlin.Unit.INSTANCE;
                });
            });
            assertTrue(adopted.await(2, TimeUnit.SECONDS));
            motion.ended(903); drainMotion(motion); instrumentation.waitForIdleSync();
            assertEquals(1, handles.get()); assertEquals(1, completions.get());
            assertFalse(RecentsAnimation.Companion.getActive());
            assertTrue(HistoryAnimation.Companion.getActive());
            assertEquals(android.view.View.VISIBLE, panel.get().getVisibility());
            if (failure.get() != null) throw new AssertionError(failure.get());
        } finally {
            history.close(); motion.destroy(); instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(previousHost);
                HistoryAnimation.Companion.setBackdrop(previousBackdrop);
                RecentsAnimation.Companion.setOverviewBackdrop(previousOverviewBackdrop);
                var view = panel.get();
                if (view != null) ((FrameLayout) view.getParent()).removeView(view);
            });
        }
    }
}
