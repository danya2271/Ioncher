package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class WindowTrajectoryTest {
    private final float[] source={0,0,1080,2400}, icon={80,1900,220,2040};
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
        closing.step(.26);assertEquals(icon[0],closing.value(0),0);assertEquals(0,closing.alpha(),0);
    }
}
