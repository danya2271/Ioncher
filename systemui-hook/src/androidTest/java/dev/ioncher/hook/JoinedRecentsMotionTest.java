package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Choreographer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.Protocol;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Production Shell clock/state, synthetic task metadata (no surface capabilities). */
@RunWith(AndroidJUnit4.class)
public class JoinedRecentsMotionTest {
    private static Bundle task(int id) {
        Bundle task = new Bundle();
        task.putInt("taskId", id); task.putParcelable("bounds", new Rect(0,0,1080,1920));
        task.putParcelable("icon", new Rect(80+id*20,1600,220+id*20,1740));
        return task;
    }
    private interface Work { void run(ShellRecentsMotion motion, Output output) throws Exception; }
    private static final class Output implements ShellRecentsMotion.Output {
        RectF[] bounds;
        float[] alpha;
        IFrameCommit commit;
        int completions;
        boolean home;
        boolean allowTakeover;
        Bundle[] poses;
        @Override public void frame(int[] ids, RectF[] b, float[] a, float[] r, float depth, int destination, IFrameCommit c) {
            bounds = new RectF[b.length];
            for (int i=0;i<b.length;i++) bounds[i]=new RectF(b[i]);
            alpha=a.clone(); if(c!=null) commit=c;
        }
        @Override public void takeover(Bundle[] p,float v,int d,float s,float h) {
            assertTrue("Unexpected takeover",allowTakeover);poses=p;
        }
        @Override public void complete(boolean toHome) { completions++; home=toHome; }
        @Override public void failed() { fail("Unexpected Shell failure"); }
    }
    private void shell(Work work) throws Exception {
        HandlerThread thread=new HandlerThread("JoinedRecentsTest");thread.start();
        var completed=new CountDownLatch(1);var error=new AtomicReference<Throwable>();
        new Handler(thread.getLooper()).post(()->{
            Output output=new Output();ShellRecentsMotion motion=new ShellRecentsMotion(List.of(task(1)),output);
            try { work.run(motion,output); } catch(Throwable e){error.set(e);}
            finally{motion.close();completed.countDown();}
        });
        try {
            assertTrue("Shell stalled",completed.await(3,TimeUnit.SECONDS));
            if(error.get()!=null)throw new AssertionError(error.get());
        } finally { thread.quitSafely();thread.join(1000); }
    }
    @Test public void openingJoinsWithoutFinishingReturnAndThirdLaunchRetargetsSecond() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();
            motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            motion.doFrame(now+40_000_000);RectF before=new RectF(output.bounds[0]);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            assertTrue(motion.join(task(2),now+40_000_000));
            motion.doFrame(now+40_000_000);
            assertEquals("Joining snapped old return",before,output.bounds[0]);
            assertEquals(new RectF(task(2).getParcelable("icon",Rect.class)),output.bounds[1]);
            assertEquals(0,output.completions);assertNull(output.commit);
            motion.doFrame(now+110_000_000);RectF second=new RectF(output.bounds[1]);
            assertTrue(output.bounds[0].width()<before.width());
            assertTrue(output.bounds[1].width()>140);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            assertTrue(motion.join(task(3),now+110_000_000));motion.doFrame(now+110_000_000);
            assertEquals("Third launch reset second window",second,output.bounds[1]);
            motion.doFrame(now+650_000_000);
            assertNotNull(output.commit);assertEquals(0,output.completions);
            assertEquals(new RectF(0,0,1080,1920),output.bounds[2]);
            assertEquals(0,output.alpha[0],0);assertEquals(0,output.alpha[1],0);assertEquals(1,output.alpha[2],0);
            output.commit.committed(1);output.commit.committed(1);
            assertEquals(1,output.completions);assertFalse(output.home);
        });
    }
    @Test public void caughtOpeningReturnsFromCurrentPoseToItsOwnIcon() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));assertTrue(motion.join(task(2),now));
            motion.doFrame(now+80_000_000);RectF before=new RectF(output.bounds[1]);
            assertTrue(motion.openingTask());assertTrue(motion.requestCatch());motion.catchGesture();
            motion.update(0,Protocol.GESTURE_DRAG,0,0);motion.doFrame(now+90_000_000);
            assertEquals("Catch snapped opening window",before,output.bounds[1]);
            motion.update(.1f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now+110_000_000);
            motion.doFrame(now+650_000_000);
            assertEquals(new RectF(task(2).getParcelable("icon",Rect.class)),output.bounds[1]);
            assertNotNull(output.commit);output.commit.committed(1);
            assertEquals(1,output.completions);assertTrue(output.home);
        });
    }
    @Test public void nextAppCanJoinWhileTheLastHomeFrameIsWaitingForAck() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime(); motion.update(.4f,Protocol.GESTURE_HOME,2,0); motion.doFrame(now);
            motion.doFrame(now+350_000_000); var oldEndpoint=output.commit;
            assertNotNull(oldEndpoint);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            oldEndpoint.committed(1); assertEquals(0,output.completions);
            assertTrue(motion.join(task(2),now+350_000_000)); motion.presentJoin();
            assertEquals(new RectF(task(1).getParcelable("icon",Rect.class)),output.bounds[0]);
            assertEquals(new RectF(task(2).getParcelable("icon",Rect.class)),output.bounds[1]);
            motion.doFrame(now+835_000_000);
            assertNotSame(oldEndpoint,output.commit);
            oldEndpoint.committed(1); assertEquals(0,output.completions);
            output.commit.committed(1); assertEquals(1,output.completions); assertFalse(output.home);
        });
    }
    @Test public void sameAppReopensFromTheLastHomeFrameAndIgnoresItsOldAck() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime(); motion.update(.4f,Protocol.GESTURE_HOME,2,0); motion.doFrame(now);
            motion.doFrame(now+350_000_000); var oldEndpoint=output.commit; RectF before=output.bounds[0];
            assertNotNull(oldEndpoint); assertTrue(motion.requestReopen());
            assertTrue(motion.reopen()); motion.doFrame(now+350_000_001);
            assertEquals(before,output.bounds[0]);
            oldEndpoint.committed(1); assertEquals(0,output.completions);
            motion.doFrame(now+840_000_000);
            assertNotSame(oldEndpoint,output.commit);
            assertEquals(new RectF(0,0,1080,1920),output.bounds[0]);
            output.commit.committed(1); assertEquals(1,output.completions); assertFalse(output.home);
        });
    }
    @Test public void missingOrCancelledOpeningCannotParkHomeForever() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            motion.doFrame(now+500_000_000);assertNull(output.commit);
            assertFalse(motion.join(new Bundle(),now+500_000_000));
            motion.cancelLaunch();motion.doFrame(now+510_000_000);
            assertNotNull(output.commit);output.commit.committed(1);assertTrue(output.home);
            assertFalse(motion.awaitLaunch(SystemClock.uptimeMillis()));
        });
    }
    @Test public void returningToEarlierTaskKeepsPoseAndRaisesItsLayer() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));assertTrue(motion.join(task(2),now));
            motion.doFrame(now+70_000_000);RectF old=new RectF(output.bounds[0]),second=new RectF(output.bounds[1]);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));assertTrue(motion.join(task(1),now+70_000_000));
            motion.doFrame(now+70_000_000);
            assertEquals(old,output.bounds[0]);assertEquals(second,output.bounds[1]);
            assertEquals("Existing task was duplicated",2,output.bounds.length);
            assertTrue("Reused window stayed behind a closing app",motion.layer(1)>motion.layer(2));
            motion.doFrame(now+650_000_000);
            assertEquals(new RectF(0,0,1080,1920),output.bounds[0]);assertEquals(0,output.alpha[1],0);
            output.commit.committed(1);assertEquals(1,output.completions);assertFalse(output.home);
        });
    }
    @Test public void holdDuringJoinedOpeningHandsBothCurrentPosesToOverview() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));assertTrue(motion.join(task(2),now));
            motion.doFrame(now+70_000_000);RectF before=new RectF(output.bounds[1]);
            assertTrue(motion.requestCatch());motion.catchGesture();
            output.allowTakeover=true;motion.update(0,Protocol.GESTURE_RECENTS,0,0);motion.doFrame(now+80_000_000);
            assertNotNull(output.poses);assertEquals(2,output.poses.length);
            double[] pose=output.poses[1].getDoubleArray("motion");
            assertEquals(before,new RectF((float)pose[0],(float)pose[2],(float)pose[4],(float)pose[6]));
            assertEquals(0,output.completions);assertNull(output.commit);
        });
    }
    @Test public void twoPendingLaunchesKeepTheirIndependentAdmissionUntilBothArrive() throws Exception {
        shell((motion,output)->{
            long now=System.nanoTime();motion.update(.4f,Protocol.GESTURE_HOME,2,0);motion.doFrame(now);
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            assertTrue(motion.awaitLaunch(SystemClock.uptimeMillis()));
            assertTrue(motion.join(task(2),now+50_000_000));
            motion.doFrame(now+500_000_000);
            assertNull("First arrival completed with a second window still pending",output.commit);
            assertTrue("First arrival erased second launch admission",motion.join(task(3),now+500_000_000));
            motion.doFrame(now+1_020_000_000);
            assertEquals(3,output.bounds.length);assertNotNull(output.commit);
            assertEquals(new RectF(0,0,1080,1920),output.bounds[2]);
            output.commit.committed(1);assertEquals(1,output.completions);
        });
    }
    @Test public void downBrakesThePresentedPoseEvenAcrossTheOldHomeDeadline() throws Exception {
        shell((motion, output) -> {
            long now = System.nanoTime();
            motion.update(.45f, Protocol.GESTURE_HOME, 2, 0); motion.doFrame(now);
            motion.doFrame(now + 55_000_000);
            var moving = new RectF(output.bounds[0]); float zoom = motion.wallpaperInset();
            assertTrue(motion.homeTap(android.view.MotionEvent.ACTION_DOWN, SystemClock.uptimeMillis()));
            motion.doFrame(now + 56_000_000);
            assertEquals(moving, output.bounds[0]); assertEquals(zoom, motion.wallpaperInset(), 0);
            motion.doFrame(now + 88_000_000);
            var slowing = new RectF(output.bounds[0]);
            assertTrue(slowing.width() < moving.width()); assertTrue(motion.wallpaperInset() < zoom);
            motion.doFrame(now + 410_000_000);
            var stopped = new RectF(output.bounds[0]); float stoppedZoom = motion.wallpaperInset();
            assertTrue(stopped.width() > 140); assertNull(output.commit);
            assertTrue(motion.homeTap(android.view.MotionEvent.ACTION_UP, SystemClock.uptimeMillis()));
            assertTrue(motion.requestReopen()); assertTrue(motion.reopen());
            motion.doFrame(now + 410_000_001);
            assertEquals(stopped, output.bounds[0]); assertEquals(stoppedZoom, motion.wallpaperInset(), 0);
            motion.doFrame(now + 520_000_000);
            assertTrue(output.bounds[0].width() > stopped.width());
            assertTrue(motion.wallpaperInset() > stoppedZoom); assertEquals(0, output.completions);
            motion.doFrame(now + 910_000_000); output.commit.committed(1); output.commit.committed(1);
            assertEquals(1, output.completions); assertFalse(output.home);
        });
    }
    @Test public void cancellingABrakedTapFinishesHomeWithoutOldAcknowledgement() throws Exception {
        shell((motion, output) -> {
            long now = System.nanoTime();
            motion.update(.4f, Protocol.GESTURE_HOME, 2, 0); motion.doFrame(now);
            motion.doFrame(now + 350_000_000); var old = output.commit;
            assertNotNull(old);
            assertTrue(motion.homeTap(android.view.MotionEvent.ACTION_DOWN, SystemClock.uptimeMillis()));
            old.committed(1); assertEquals(0, output.completions);
            motion.doFrame(now + 365_000_000);
            assertTrue(motion.homeTap(android.view.MotionEvent.ACTION_CANCEL, SystemClock.uptimeMillis()));
            motion.doFrame(now + 430_000_000); motion.doFrame(now + 800_000_000);
            assertNotSame(old, output.commit); old.committed(1); assertEquals(0, output.completions);
            output.commit.committed(1); assertEquals(1, output.completions); assertTrue(output.home);
            assertFalse(motion.homeTap(android.view.MotionEvent.ACTION_DOWN, SystemClock.uptimeMillis()));
        });
    }
}
