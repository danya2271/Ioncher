package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Choreographer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.Protocol;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShellRecentsMotionTest {
    private Bundle task() {
        Bundle task = new Bundle(); task.putInt("taskId",42);
        task.putParcelable("bounds",new Rect(0,0,1080,1920));
        task.putParcelable("icon",new Rect(80,1600,220,1740));
        return task;
    }
    @Test public void releaseBeforeTargetsAdoptsTheOpeningPoseAndBrakesBeforeReturningHome() throws Exception {
        HandlerThread thread = new HandlerThread("ShellEarlyHomeTest"); thread.start();
        Handler shell = new Handler(thread.getLooper());
        var finished = new CountDownLatch(1); var failure = new AtomicReference<Throwable>();
        shell.post(() -> {
            ShellRecentsMotion motion = null;
            try {
                var opening = new dev.ioncher.bridge.WindowTrajectory(new float[]{0,0,1080,1920},
                    new float[]{80,1600,220,1740}, true, null);
                opening.advanceTo(.34); // Wallpaper is already zoomed past the fresh close value.
                var inherited = opening.snapshot();
                RectF presented = GestureHandoff.bounds(inherited);
                Bundle target = task(); target.putDoubleArray("motion", inherited);
                var last = new AtomicReference<RectF>(); var commit = new AtomicReference<IFrameCommit>();
                var completions = new AtomicInteger();
                motion = new ShellRecentsMotion(List.of(target), opening.depth(), opening.wallpaperInset(),
                    (float) inherited[11], opening.wallpaperVelocity(), new ShellRecentsMotion.Output() {
                        @Override public void frame(int[] ids, RectF[] b, float[] a, float[] r, float d,
                                                    int destination, IFrameCommit ack) {
                            assertEquals(Protocol.GESTURE_HOME, destination);
                            last.set(new RectF(b[0])); commit.set(ack);
                        }
                        @Override public void takeover(Bundle[] p, float v, int d, float s, float h) { fail("Unexpected takeover"); }
                        @Override public void complete(boolean home) { assertTrue(home); completions.incrementAndGet(); }
                        @Override public void failed() { fail("Early HOME motion failed"); }
                    });
                long now = System.nanoTime();
                motion.update(.44f, Protocol.GESTURE_HOME, 4, 0); motion.doFrame(now);
                assertEquals(presented, last.get());
                assertEquals(opening.wallpaperInset(), motion.wallpaperInset(), 0);
                assertEquals(opening.depth(), motion.backdrop(), 0);
                assertNull(commit.get());
                motion.doFrame(now + 4_000_000L);
                assertTrue("Opening speed was cut abruptly", last.get().width() > presented.width());
                assertTrue(motion.wallpaperInset() > opening.wallpaperInset());
                motion.doFrame(now + 64_000_000L);
                assertTrue(last.get().width() < presented.width());
                assertTrue(motion.wallpaperInset() < opening.wallpaperInset());
                motion.doFrame(now + 325_000_000L);
                assertEquals(new RectF(80, 1600, 220, 1740), last.get());
                assertEquals(0f, motion.wallpaperInset(), 0);
                assertEquals(0f, motion.backdrop(), 0);
                assertNotNull(commit.get()); assertEquals(0, completions.get());
                commit.get().committed(42); commit.get().committed(42);
                assertEquals(1, completions.get());
            } catch (Throwable error) { failure.set(error); }
            finally { if (motion != null) motion.close(); finished.countDown(); }
        });
        try { assertTrue(finished.await(2, TimeUnit.SECONDS)); if (failure.get() != null) throw new AssertionError(failure.get()); }
        finally { thread.quitSafely(); thread.join(1000); }
    }
    @Test public void firstInputAndReleasePublishInlineWhileMovesCoalesceToVsync() throws Exception {
        HandlerThread thread = new HandlerThread("ShellInputLatencyTest"); thread.start();
        Handler shell = new Handler(thread.getLooper());
        var finished = new CountDownLatch(1); var failure = new AtomicReference<Throwable>();
        shell.post(() -> {
            ShellRecentsMotion motion = null;
            try {
                var frames = new AtomicInteger(); var last = new AtomicReference<RectF>();
                motion = new ShellRecentsMotion(List.of(task()), new ShellRecentsMotion.Output() {
                    @Override public void frame(int[] ids, RectF[] b, float[] a, float[] r, float d, int target, IFrameCommit c) {
                        assertSame(thread.getLooper(), android.os.Looper.myLooper());
                        last.set(new RectF(b[0])); frames.incrementAndGet();
                    }
                    @Override public void takeover(Bundle[] p, float v, int d, float s, float h) { fail("Unexpected handoff"); }
                    @Override public void complete(boolean home) { fail("Unexpected endpoint"); }
                    @Override public void failed() { fail("Input motion failed"); }
                });
                motion.input(.2f, Protocol.GESTURE_DRAG, 2, 0);
                assertEquals("First pose waited for another vsync", 1, frames.get());
                assertTrue(last.get().width() < 1080);
                for (int i = 0; i < 10; i++) motion.input(.3f+i*.01f, Protocol.GESTURE_DRAG, 2, 0);
                assertEquals("MOVE wrote outside the frame clock", 1, frames.get());
                motion.input(.4f, Protocol.GESTURE_HOME, 3, 0);
                assertEquals("Release waited for another vsync", 2, frames.get());
                RectF before = new RectF(last.get());
                assertTrue(motion.requestCatch()); motion.catchGesture();
                motion.input(0, Protocol.GESTURE_DRAG, 0, 0);
                assertEquals("Caught gesture waited for another vsync", 3, frames.get());
                assertEquals("Catch reset the visible pose", before, last.get());
                motion.close(); motion.input(.5f, Protocol.GESTURE_HOME, 3, 0);
                assertEquals("Closed motion published input", 3, frames.get());
            } catch (Throwable error) { failure.set(error); }
            finally { if (motion != null) motion.close(); finished.countDown(); }
        });
        try { assertTrue(finished.await(2, TimeUnit.SECONDS)); if (failure.get()!=null) throw new AssertionError(failure.get()); }
        finally { thread.quitSafely(); thread.join(1000); }
    }
    @Test public void homeMovesAndCompletesOnShellWithoutLauncherOrUiFrames() throws Exception {
        HandlerThread thread = new HandlerThread("ShellMotionTest"); thread.start();
        Handler shell = new Handler(thread.getLooper());
        CountDownLatch moving=new CountDownLatch(1),endpoint=new CountDownLatch(1),finished=new CountDownLatch(1);
        AtomicInteger frames=new AtomicInteger(),completions=new AtomicInteger();
        AtomicReference<Throwable> failure=new AtomicReference<>();
        AtomicReference<ShellRecentsMotion> owner=new AtomicReference<>();
        AtomicReference<IFrameCommit> ack=new AtomicReference<>();
        try {
            shell.post(()->{
                try {
                    var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                        @Override public void frame(int[] tasks,RectF[] bounds,float[] alpha,float[] radius,
                                float depth,int destination,IFrameCommit commit) {
                            try {
                                assertSame(thread.getLooper(),android.os.Looper.myLooper());
                                frames.incrementAndGet();
                                if(destination==Protocol.GESTURE_DRAG){
                                    assertTrue(bounds[0].width()<1080);moving.countDown();
                                }
                                if(commit!=null){
                                    assertEquals(new RectF(80,1600,220,1740),bounds[0]);
                                    assertEquals(0,alpha[0],0);assertEquals(0,depth,0);
                                    ack.set(commit);endpoint.countDown();
                                }
                            }catch(Throwable error){failure.set(error);moving.countDown();endpoint.countDown();}
                        }
                        @Override public void takeover(Bundle[] poses,float p,int d,float v,float h){failure.set(new AssertionError("Unexpected launcher handoff"));}
                        @Override public void complete(boolean home){completions.incrementAndGet();finished.countDown();}
                        @Override public void failed(){failure.set(new AssertionError("Local motion failed"));moving.countDown();endpoint.countDown();}
                    });
                    owner.set(motion);motion.update(.4f,Protocol.GESTURE_DRAG,3,0);
                }catch(Throwable error){failure.set(error);moving.countDown();endpoint.countDown();}
            });
            assertTrue(moving.await(1,TimeUnit.SECONDS));
            long released=android.os.SystemClock.uptimeMillis();
            shell.post(()->owner.get().update(.4f,Protocol.GESTURE_HOME,3,0));
            assertTrue(endpoint.await(1,TimeUnit.SECONDS));
            assertTrue("HOME retained a long tail",android.os.SystemClock.uptimeMillis()-released<450);
            assertTrue(frames.get()>=3);assertEquals(0,completions.get());
            if(failure.get()!=null)throw new AssertionError(failure.get());
            ack.get().committed(1);
            assertTrue(finished.await(1,TimeUnit.SECONDS));assertEquals(1,completions.get());
            ack.get().committed(1);assertEquals("Duplicate commit completed HOME twice",1,completions.get());
        }finally{shell.post(()->{if(owner.get()!=null)owner.get().close();thread.quitSafely();});thread.join(1000);}
    }
    @Test public void catchCannotOvertakePublicationOfThePoseItWillInherit() throws Exception {
        HandlerThread thread=new HandlerThread("ShellPublishTest");thread.start();Handler shell=new Handler(thread.getLooper());
        var publishing=new CountDownLatch(1);var release=new CountDownLatch(1);var requested=new CountDownLatch(1);
        var caught=new CountDownLatch(1);var failure=new AtomicReference<Throwable>();
        var owner=new AtomicReference<ShellRecentsMotion>();var last=new AtomicReference<RectF>();
        var worker=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            shell.post(()->{
                try {
                    var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                        @Override public void frame(int[] ids,RectF[] b,float[] a,float[] r,float d,int target,IFrameCommit c){
                            last.set(new RectF(b[0]));publishing.countDown();
                            try{assertTrue(release.await(1,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                        }
                        @Override public void takeover(Bundle[] p,float v,int d,float s,float h){}
                        @Override public void complete(boolean home){failure.set(new AssertionError("Unexpected finish"));}
                        @Override public void failed(){failure.set(new AssertionError("Publish failed"));}
                    });
                    owner.set(motion);motion.update(.4f,Protocol.GESTURE_HOME,3,0);motion.doFrame(System.nanoTime());
                    Choreographer.getInstance().removeFrameCallback(motion);
                }catch(Throwable error){failure.set(error);publishing.countDown();}
            });
            assertTrue(publishing.await(1,TimeUnit.SECONDS));
            var result=worker.submit(()->{requested.countDown();return owner.get().requestCatch();});
            assertTrue(requested.await(1,TimeUnit.SECONDS));
            try{result.get(80,TimeUnit.MILLISECONDS);fail("Catch overtook publication of its inherited pose");}
            catch(java.util.concurrent.TimeoutException expected){}
            RectF before=new RectF(last.get());release.countDown();assertTrue(result.get(1,TimeUnit.SECONDS));
            shell.post(()->{
                try{owner.get().catchGesture();owner.get().update(0,Protocol.GESTURE_DRAG,0,0);owner.get().doFrame(System.nanoTime());assertEquals(before,last.get());}
                catch(Throwable error){failure.set(error);}finally{owner.get().close();caught.countDown();}
            });
            assertTrue(caught.await(1,TimeUnit.SECONDS));if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{release.countDown();worker.shutdownNow();shell.post(()->{if(owner.get()!=null)owner.get().close();thread.quitSafely();});thread.join(1000);}
    }
    @Test public void caughtHomeKeepsPoseAndDoesNotFinishTheOldTrajectory() throws Exception {
        HandlerThread thread=new HandlerThread("ShellCatchTest");thread.start();Handler shell=new Handler(thread.getLooper());
        CountDownLatch finished=new CountDownLatch(1);AtomicReference<Throwable> failure=new AtomicReference<>();
        shell.post(()->{
            try {
                AtomicReference<RectF> last=new AtomicReference<>();AtomicInteger ended=new AtomicInteger();
                var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                    @Override public void frame(int[] ids,RectF[] b,float[] a,float[] r,float d,int target,IFrameCommit c){last.set(new RectF(b[0]));}
                    @Override public void takeover(Bundle[] p,float v,int d,float s,float h){}
                    @Override public void complete(boolean home){ended.incrementAndGet();}
                    @Override public void failed(){throw new AssertionError("Catch motion failed");}
                });
                long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,3,0);motion.doFrame(now);
                motion.doFrame(now+60_000_000);RectF before=new RectF(last.get());
                assertTrue(motion.requestCatch());motion.catchGesture();
                motion.update(0,Protocol.GESTURE_DRAG,0,0);motion.doFrame(now+70_000_000);
                assertEquals(before,last.get());assertEquals(0,ended.get());motion.close();
            }catch(Throwable error){failure.set(error);}finally{finished.countDown();}
        });
        try{assertTrue(finished.await(2,TimeUnit.SECONDS));if(failure.get()!=null)throw new AssertionError(failure.get());}
        finally{thread.quitSafely();thread.join(1000);}
    }
    @Test public void overviewTransfersTheLastPoseExactlyOnceAndStopsLocalWriting() throws Exception {
        HandlerThread thread=new HandlerThread("ShellTakeoverTest");thread.start();Handler shell=new Handler(thread.getLooper());
        CountDownLatch finished=new CountDownLatch(1);AtomicReference<Throwable> failure=new AtomicReference<>();
        AtomicInteger handoffs=new AtomicInteger(),frames=new AtomicInteger();
        shell.post(()->{
            try{
                AtomicReference<RectF> last=new AtomicReference<>();
                var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                    @Override public void frame(int[] ids,RectF[] bounds,float[] a,float[] r,float d,int target,IFrameCommit c){last.set(new RectF(bounds[0]));frames.incrementAndGet();}
                    @Override public void takeover(Bundle[] poses,float p,int d,float v,float h){
                        double[] pose=poses[0].getDoubleArray("motion");
                        assertEquals(last.get(),new RectF((float)pose[0],(float)pose[2],(float)pose[4],(float)pose[6]));
                        assertEquals(Protocol.GESTURE_RECENTS,d);handoffs.incrementAndGet();
                    }
                    @Override public void complete(boolean home){fail("Unexpected HOME finish");}
                    @Override public void failed(){fail("Motion failed");}
                });
                motion.update(.5f,Protocol.GESTURE_RECENTS,0,0);
                motion.doFrame(System.nanoTime());int before=frames.get();
                motion.update(.8f,Protocol.GESTURE_HOME,4,0);motion.doFrame(System.nanoTime()+20_000_000);
                assertEquals(before,frames.get());assertEquals(1,handoffs.get());motion.close();
            }catch(Throwable error){failure.set(error);}finally{finished.countDown();}
        });
        try{assertTrue(finished.await(2,TimeUnit.SECONDS));if(failure.get()!=null)throw new AssertionError(failure.get());}
        finally{thread.quitSafely();thread.join(1000);}
    }
    @Test public void reopeningAndClosingCanAlternateBeforeEitherEndpoint() throws Exception {
        HandlerThread thread=new HandlerThread("ShellReopenTest");thread.start();Handler shell=new Handler(thread.getLooper());
        var finished=new CountDownLatch(1);var failure=new AtomicReference<Throwable>();
        shell.post(()->{
            try {
                var last=new AtomicReference<RectF>();var ack=new AtomicReference<IFrameCommit>();
                var completions=new AtomicInteger();
                var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                    @Override public void frame(int[] ids,RectF[] b,float[] a,float[] r,float depth,int target,IFrameCommit commit){last.set(new RectF(b[0]));if(commit!=null)ack.set(commit);}
                    @Override public void takeover(Bundle[] p,float v,int d,float s,float h){fail("Unexpected takeover");}
                    @Override public void complete(boolean home){assertFalse("Reopen finished HOME",home);completions.incrementAndGet();}
                    @Override public void failed(){fail("Reopen failed");}
                });
                long now=System.nanoTime();
                for(int turn=0;turn<20;turn++){
                    motion.update(.4f,Protocol.GESTURE_HOME,3,0);motion.doFrame(now);
                    motion.doFrame(now+50_000_000L);RectF before=new RectF(last.get());
                    assertTrue(motion.requestReopen());motion.reopen();motion.doFrame(now+60_000_000L);
                    assertEquals("Reopen jumped to icon/fullscreen",before,last.get());
                    motion.doFrame(now+120_000_000L);
                    before=new RectF(last.get());assertTrue(motion.requestCatch());motion.catchGesture();
                    motion.update(0,Protocol.GESTURE_DRAG,0,0);motion.doFrame(now+130_000_000L);
                    assertEquals("Reclosing jumped",before,last.get());assertEquals(0,completions.get());now+=200_000_000L;
                }
                motion.update(.4f,Protocol.GESTURE_HOME,3,0);motion.doFrame(now);
                assertTrue(motion.requestReopen());motion.reopen();motion.doFrame(now+1);
                motion.doFrame(now+500_000_001L);assertEquals(new RectF(0,0,1080,1920),last.get());
                assertNotNull(ack.get());assertFalse(motion.requestReopen());
                ack.get().committed(1);ack.get().committed(1);assertEquals(1,completions.get());motion.close();
            }catch(Throwable error){failure.set(error);}finally{finished.countDown();}
        });
        try{assertTrue(finished.await(2,TimeUnit.SECONDS));if(failure.get()!=null)throw new AssertionError(failure.get());}
        finally{thread.quitSafely();thread.join(1000);}
    }
    @Test public void rejectedLaunchClaimUnfreezesTheExistingHomeReturn() throws Exception {
        HandlerThread thread=new HandlerThread("ShellResumeRejectTest");thread.start();Handler shell=new Handler(thread.getLooper());
        var finished=new CountDownLatch(1);var failure=new AtomicReference<Throwable>();
        shell.post(()->{
            try {
                var frames=new AtomicInteger();var completed=new AtomicInteger();
                var ack=new AtomicReference<IFrameCommit>();
                var motion=new ShellRecentsMotion(List.of(task()),new ShellRecentsMotion.Output(){
                    @Override public void frame(int[] ids,RectF[] b,float[] a,float[] r,float d,int target,IFrameCommit c){frames.incrementAndGet();if(c!=null)ack.set(c);}
                    @Override public void takeover(Bundle[] p,float v,int d,float s,float h){fail("Unexpected handoff");}
                    @Override public void complete(boolean home){assertTrue(home);completed.incrementAndGet();}
                    @Override public void failed(){fail("Rejected claim broke HOME");}
                });
                long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,3,0);motion.doFrame(now);
                assertTrue(motion.requestReopen());int before=frames.get();motion.doFrame(now+30_000_000L);
                assertTrue("The return froze while a launch claim was pending", frames.get()>before);
                motion.cancelReopenRequest();
                motion.doFrame(now+50_000_000L);assertTrue(frames.get()>before);
                motion.doFrame(now+350_000_000L);assertNotNull(ack.get());
                ack.get().committed(1);assertEquals(1,completed.get());motion.close();
            }catch(Throwable error){failure.set(error);}finally{finished.countDown();}
        });
        try{assertTrue(finished.await(2,TimeUnit.SECONDS));if(failure.get()!=null)throw new AssertionError(failure.get());}
        finally{thread.quitSafely();thread.join(1000);}
    }
}
