package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class WindowTrajectoryTest {
    private final float[] source={0,0,1080,2400}, icon={80,1900,220,2040};
    @Test public void restingWindowMatchesThePreviousSpringAndQuadraticClose() {
        for (boolean opening : new boolean[]{false, true}) {
            var state = new WindowTrajectory(source, icon, opening, null);
            double duration = state.durationMillis() / 1000.0;
            for (int i = 0; i < 100; i++) {
                double t = i / 100.0, seconds = duration * t;
                double w = 2 * Math.PI * 5.2 * WindowTrajectory.OPEN_MILLIS / 1000.0 * t;
                double eased = opening ? 1 - (1 + w) * Math.exp(-w) : t * (2 - t);
                state.advanceTo(seconds);
                for (int axis = 0; axis < 4; axis++) {
                    double start = (opening ? icon : source)[axis], end = (opening ? source : icon)[axis];
                    assertEquals(start + (end - start) * eased, state.value(axis), .001);
                }
                assertFalse(state.settled());
            }
            state.advanceTo(duration);
            assertTrue(state.settled());
            state.advanceTo(0); // A stale sample cannot move away from the committed endpoint.
            assertEquals((opening ? source : icon)[0], state.value(0), 0);
        }
    }

    @Test public void interruptedWindowKeepsAdmissibleMomentumAndAValidFirstControl() {
        double[] moving = {100, 50, 200, 100, 700, -80, 1600, -150, 1, 0, .4, 0, 30, 0};
        var close = new WindowTrajectory(source, new float[]{200, 1900, 400, 2040}, false, moving);
        close.advanceTo(0);
        var first = close.snapshot();
        assertEquals(50, first[1], 1e-8);
        assertEquals(-80, first[5], 1e-8);
        assertEquals("Momentum away from the new target must not continue", 0, first[7], 0);
        double[] narrow = {100, 100000, 100, 100000, 101, -100000, 101, -100000, .3, 0, .5, 0, 0, 0};
        var forward = new WindowTrajectory(new float[]{200, 200, 201, 201}, icon, true, narrow);
        for (int i = 0; i <= 100; i++) {
            forward.advanceTo(forward.durationMillis() * i / 100000.0);
            var f = forward.snapshot();
            assertTrue(f[4] - f[0] >= 1 - 1e-10);
            assertTrue(f[6] - f[2] >= 1 - 1e-10);
        }
    }
    @Test public void twoTasksAndRepeatedReversalsHaveIndependentContinuousPoses() {
        for(double hz:new double[]{60,90,120}) {
            var state=new WindowTrajectory(source,icon,true,null);
            var other=new WindowTrajectory(source,icon,true,null);
            for(int turn=0;turn<100;turn++){
                state.step(3/hz);double[] before=state.snapshot();
                state=new WindowTrajectory(source,icon,turn%2!=0,before);
                for(int i=0;i<7;i++)assertEquals(before[i*2],state.snapshot()[i*2],1e-5);
                assertTrue(state.value(2)>state.value(0));assertTrue(state.value(3)>state.value(1));
                assertTrue(state.alpha()>=0 && state.alpha()<=1);
                assertEquals(icon[0],other.value(0),0);
            }
            state.step(1);assertTrue(state.settled());
        }
    }
    @Test public void nativeAndFallbackSnapshotAlphaDoesNotDoubleRevealOnReversal() {
        var opening=new WindowTrajectory(source,icon,true,null);opening.step(.008);
        double[] before=opening.snapshot();assertTrue(before[8]>0 && before[8]<1);
        var closing=new WindowTrajectory(source,icon,false,before);
        assertEquals(before[8],closing.alpha(),1e-6);
        closing.step(closing.durationMillis() / 1000.0);assertEquals(icon[0],closing.value(0),0);assertEquals(0,closing.alpha(),0);
    }
}
