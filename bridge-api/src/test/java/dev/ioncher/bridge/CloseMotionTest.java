package dev.ioncher.bridge;
import org.junit.Test;
import static org.junit.Assert.*;
public class CloseMotionTest {
    @Test public void closeIsDirectionalBoundedAndHasNoHalfSecondTail() {
        double[] pose = {100,-100000,200,-100000,900,100000,1800,100000,1,3,.7,4,20,-100};
        double[] target = {300,1900,440,2040,0,0,30};
        var motion = new CloseMotion(pose, target, 2400, 5);
        assertTrue(motion.durationMillis() >= AnimationSettings.DEFAULT.duration(140) &&
            motion.durationMillis() <= AnimationSettings.DEFAULT.duration(260));
        for (int n=0; n<=100; n++) {
            double[] frame = motion.sample(motion.durationMillis() * n / 100000.0);
            for (int i=0; i<6; i++) {
                assertTrue(frame[i*3] >= Math.min(pose[i*2], target[i]) - 1e-6);
                assertTrue(frame[i*3] <= Math.max(pose[i*2], target[i]) + 1e-6);
            }
            assertTrue(frame[18]>=0 && frame[18]<=Math.min(frame[6]-frame[0],frame[9]-frame[3])/2);
            assertTrue(frame[6] > frame[0]); assertTrue(frame[9] > frame[3]);
        }
        double[] finalFrame = motion.sample(motion.durationMillis() / 1000.0);
        for (int i=0; i<7; i++) { assertEquals(target[i],finalFrame[i*3],0); assertEquals(0,finalFrame[i*3+1],0); }
    }
    @Test public void durationRespondsToDistanceAndSpeedAndRejectsInvalidInput() {
        assertTrue(NativeMotion.settlementMillis(.1f,0) < NativeMotion.settlementMillis(1,0));
        assertTrue(NativeMotion.settlementMillis(.5f,5) < NativeMotion.settlementMillis(.5f,0));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.settlementMillis(Float.NaN,0));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.settlementMillis(.5f,-1));
    }
}
