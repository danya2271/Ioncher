package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class RecentsGestureTest {
    @Test public void smallHoldJitterAndSlowDeliberateTravelEnterOverview() {
        for(int hz : new int[]{60,90,120}) {
            var gesture = begin();gesture.move(500,2090,1100);
            for(int n=1;n<=(int)(hz*.12);n++)gesture.move(500,2090+(n%2==0?-2:2),1100+n*1000/hz);
            assertEquals(Protocol.GESTURE_RECENTS,gesture.end(500,2090,1230,false));
        }
        var gesture=begin();
        for(int n=1;n<=12;n++)gesture.move(500,2390-n*40,1000+n*100);
        assertEquals(Protocol.GESTURE_RECENTS,gesture.end(500,1910,2200,false));
    }
    private RecentsGesture begin() {
        var gesture = new RecentsGesture();
        gesture.begin(500, 2390, 1000, 2400, 20);
        return gesture;
    }
    @Test public void preparingWindowDoesNotClaimATap() {
        var gesture = begin();
        assertFalse(gesture.shouldCapture());
        gesture.move(501, 2385, 1016);
        assertFalse(gesture.shouldCapture());
        assertEquals(Protocol.GESTURE_CANCEL, gesture.end(501, 2385, 1080, false));
    }
    @Test public void upwardFlingGoesHome() {
        var gesture = begin();
        gesture.move(500, 2220, 1040);
        assertTrue(gesture.shouldCapture());
        assertEquals(Protocol.GESTURE_HOME, gesture.end(500, 1960, 1100, false));
    }
    @Test public void pauseOpensOverviewAndLongMovingSwipeDoesNot() {
        var gesture = begin();
        gesture.move(500, 1850, 1300);
        assertEquals(Protocol.GESTURE_RECENTS, gesture.end(500, 1850, 1500, false));
        gesture = begin();
        gesture.move(500, 2200, 1200);
        gesture.move(500, 2000, 1400);
        assertEquals(Protocol.GESTURE_HOME, gesture.end(500, 1800, 1600, false));
    }
    @Test public void returningFingerToBottomCancels() {
        var gesture = begin();
        gesture.move(500, 1700, 1200);
        gesture.move(500, 2100, 1320);
        assertEquals(Protocol.GESTURE_CANCEL, gesture.end(500, 2380, 1400, false));
    }
    @Test public void horizontalAndCancelledStreamsNeverCommitHome() {
        var gesture = begin();
        gesture.move(50, 2340, 1200);
        assertFalse(gesture.shouldCapture());
        assertEquals(Protocol.GESTURE_CANCEL, gesture.end(50, 2340, 1250, false));
        gesture = begin();
        gesture.move(500, 1750, 1200);
        assertEquals(Protocol.GESTURE_CANCEL, gesture.end(500, 1750, 1250, true));
    }
    @Test public void progressIsBoundedAndReversible() {
        var gesture = begin();
        gesture.move(500, 1600, 1200);
        float progress = gesture.progress();
        gesture.move(500, 2000, 1300);
        assertTrue(gesture.progress() < progress);
        gesture.move(500, -10000, 1400);
        assertEquals(1f, gesture.progress(), 0);
    }
    @Test public void releaseVelocityAndHorizontalOffsetRemainBoundedAndPauseDecaysVelocity() {
        var gesture = begin();
        gesture.move(600, 1800, 1100);
        assertTrue(gesture.velocity() > 0);
        assertEquals(100f / 2400, gesture.horizontal(), .0001f);
        gesture.end(600, 1800, 1600, false);
        assertEquals(0f, gesture.velocity(), .001f);
        gesture = begin();
        gesture.move(-10000, -10000, 1001);
        assertTrue(Math.abs(gesture.velocity()) <= 8);
        assertEquals(-1f, gesture.horizontal(), 0);
    }
}
