package dev.ioncher.hook;
import org.junit.Test;
import static org.junit.Assert.*;
public class RecentsMotionStateTest {
    @Test public void dragAndHomeRunWithoutAnyLauncherFrames() {
        for (double hz : new double[]{60,90,120}) {
            var state = new RecentsMotionState(new float[]{0,0,1080,2400}, null);
            state.drag(.4f,0,1_000_000_000L);
            assertEquals(1872,state.pose[6],.01);
            assertTrue(state.pose[4] - state.pose[0] < 1080);
            double[] before=state.pose.clone();
            long duration=state.close(new float[]{80,1900,220,2040},4);
            assertTrue(duration<=325);
            state.closeFrame(0); assertEquals(before[0],state.pose[0],0);
            for (int frame=0;frame/hz<duration/1000.0;frame++) {
                state.closeFrame(frame/hz);
                assertTrue(state.pose[4]>state.pose[0]);assertTrue(state.pose[6]>state.pose[2]);
            }
            state.closeFrame(duration / 1000.0);
            assertEquals(80,state.pose[0],0);assertEquals(1900,state.pose[2],0);
            assertEquals(0,state.pose[8],0);assertEquals(0,state.pose[10],0);
        }
    }
    @Test public void homeSettlementUses134PercentAndKeepsZoomAndBlurInStep() {
        float[] source = {0, 0, 1080, 2400}, icon = {80, 1900, 220, 2040};
        for (int hz : new int[]{60, 90, 120}) for (float speed : new float[]{0, 3, 8}) {
            var gesture = new RecentsMotionState(source, null);
            gesture.drag(.4f, 0, 1_000_000_000L);
            assertEquals(1f, gesture.backdrop(), 0);
            assertEquals(1.34f, WallpaperZoom.scale(gesture.wallpaperInset()), 0);
            float previous = 1;
            long duration = gesture.close(icon, speed);
            for (int i = 0; i <= Math.ceil(duration / 1000.0 * hz); i++) {
                gesture.closeFrame(i / (double) hz);
                float depth = gesture.backdrop();
                assertTrue(depth >= 0 && depth <= previous);
                assertTrue(previous - depth <= 2000.0 / (duration * hz) + .000001);
                assertEquals(.34f * depth, gesture.wallpaperInset(), .000001f);
                previous = depth;
            }
            assertEquals(0f, previous, 0);
        }
    }
    @Test public void caughtAndJoinedMotionsReuseThePresentedBackdrop() {
        float[] source = {0, 0, 1080, 2400}, icon = {80, 1900, 220, 2040};
        var gesture = new RecentsMotionState(source, null, .4f, .18f);
        gesture.drag(0, 0, 1_000_000_000L);
        long duration = gesture.close(icon, 0);
        gesture.closeFrame(duration / 2000.0);
        assertEquals(.10f, gesture.backdrop(), .000001f);
        gesture.rebase(); gesture.drag(0, 0, 1_300_000_000L);
        assertEquals(.10f, gesture.backdrop(), .000001f);
        assertEquals(.045f, gesture.wallpaperInset(), .000001f);
        gesture.reopen(.3f, .17f); gesture.reopenFrame(0);
        assertEquals(.3f, gesture.backdrop(), 0);
        assertEquals(.17f, gesture.wallpaperInset(), 0);
        gesture.reopenFrame(.2375);
        assertEquals(.825f, gesture.backdrop(), .000001f);
        assertEquals(.3425f, gesture.wallpaperInset(), .000001f);
        gesture.reopenFrame(.475);
        assertEquals(1f, gesture.backdrop(), 0);
        assertEquals(.4f, gesture.wallpaperInset(), 0);
    }
    @Test public void interruptedLaunchPreservesFirstPoseWithoutUIKitOrBinder() {
        double[] inherited={250,-200,400,-300,830,200,1430,300,1,0,.53,.4,24,-10};
        var state=new RecentsMotionState(new float[]{0,0,1080,1920},inherited);
        state.drag(0,0,1_000_000_000L);
        assertArrayEquals(inherited,state.pose,1e-5);
    }
    @Test public void caughtReturnKeepsItsPoseAtZeroFingerTravel() {
        var state = new RecentsMotionState(new float[]{0,0,1080,2400},null);
        state.drag(.45f,0,1_000_000_000L); state.close(new float[]{80,1900,220,2040},3);
        state.closeFrame(.08); double[] before = state.pose.clone();
        state.rebase(); state.drag(0,0,1_100_000_000L);
        assertArrayEquals(before,state.pose,0);
        for(int i=1;i<=100;i++) {
            state.drag(i/100f,0,1_100_000_000L+i*8_000_000L);
            assertTrue(state.pose[4]>state.pose[0]);assertTrue(state.pose[6]>state.pose[2]);
        }
    }
    @Test public void repeatedHomeOpenHomeStartsAtTheCurrentPoseAndReachesApp() {
        for (double hz : new double[]{60,90,120}) {
            var state = new RecentsMotionState(new float[]{0,0,1080,2400},null);
            long time = 1_000_000_000L;
            for (int turn=0;turn<20;turn++) {
                state.drag(.4f,0,time);
                state.close(new float[]{80,1900,220,2040},3);
                state.closeFrame(.06);
                double[] before = state.pose.clone();
                state.reopen();state.reopenFrame(0);
                for (int channel=0;channel<7;channel++) assertEquals(before[channel*2],state.pose[channel*2],0);
                for (int n=1;n<=6;n++) {
                    state.reopenFrame(n/hz);
                    assertTrue(state.pose[4]>state.pose[0]);assertTrue(state.pose[6]>state.pose[2]);
                    assertTrue(state.pose[8]>=0 && state.pose[8]<=1);
                }
                state.rebase();before=state.pose.clone();time+=200_000_000L;
                state.drag(0,0,time);assertArrayEquals(before,state.pose,0);
            }
            state.reopen();assertTrue(state.reopenFrame(.475));
            assertEquals(0,state.pose[0],0);assertEquals(2400,state.pose[6],0);
            assertEquals(1,state.pose[8],0);assertEquals(1,state.pose[10],0);assertEquals(0,state.pose[12],0);
        }
    }

}
