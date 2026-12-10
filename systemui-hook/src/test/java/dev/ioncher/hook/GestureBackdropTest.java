package dev.ioncher.hook;

import dev.ioncher.bridge.Protocol;
import org.junit.Test;
import static org.junit.Assert.*;

public class GestureBackdropTest {
    @Test public void shortGestureDevelopsBlurAndReleaseFadesAcrossTheWholeClose() {
        var backdrop = new GestureBackdrop();
        assertEquals(0, backdrop.frame(Protocol.GESTURE_DRAG, 0, 1080, 140), 0);
        float drag = backdrop.frame(Protocol.GESTURE_DRAG, .15f, 950, 140);
        assertEquals(1, drag, 0);
        assertEquals(drag, backdrop.frame(Protocol.GESTURE_HOME, .15f, 950, 140), 0);
        float middle = backdrop.frame(Protocol.GESTURE_HOME, .02f, 600, 140);
        assertTrue("Blur stayed full until the near-icon interval", middle < 1);
        assertTrue("Desktop depth erased blur before settlement", middle > .5f);
        float previous = middle;
        for (int size = 600; size >= 140; size--) {
            float current = backdrop.frame(Protocol.GESTURE_HOME, 0, size, 140);
            assertTrue(current >= 0 && current <= previous); previous = current;
        }
        assertEquals(0, previous, 0);
    }
    @Test public void directHomeCatchAndRepeatedReleasePreserveBlurStrength() {
        var backdrop = new GestureBackdrop();
        assertEquals(1, backdrop.frame(Protocol.GESTURE_HOME, .4f, 800, 140), 0);
        backdrop.frame(Protocol.GESTURE_HOME, .1f, 280, 140);
        float caught = backdrop.frame(Protocol.GESTURE_DRAG, .06f, 280, 140);
        assertEquals(caught, backdrop.frame(Protocol.GESTURE_HOME, .06f, 280, 140), .00001);
        assertEquals(0, backdrop.frame(Protocol.GESTURE_HOME, 0, 140, 140), 0);
    }
    @Test public void openingCurveStaysUnchangedAndWindowReturnFadesAcrossSettlement() {
        var backdrop = new GestureBackdrop();
        assertEquals(.3f, backdrop.window(true, .3f, 600, 140), 0);
        assertEquals(.8f, backdrop.window(true, .8f, 1000, 140), 0);
        assertEquals(.8f, backdrop.window(false, .8f, 1000, 140), 0);
        float middle = backdrop.window(false, .02f, 500, 140);
        assertTrue(middle > 0 && middle < .8f);
        assertEquals(0, backdrop.window(false, 0, 140, 140), 0);
        var closing = new GestureBackdrop();
        assertEquals(1, closing.window(false, 1, 1080, 140), 0);
    }
    @Test public void recatchingKeepsThePresentedStrengthAndOpeningReversalIsContinuous() {
        var backdrop = new GestureBackdrop();
        backdrop.frame(Protocol.GESTURE_HOME, .4f, 800, 140);
        float before = backdrop.frame(Protocol.GESTURE_HOME, .05f, 280, 140);
        assertEquals(before, backdrop.frame(Protocol.GESTURE_DRAG, .05f, 280, 140), 0);
        assertTrue(backdrop.frame(Protocol.GESTURE_DRAG, .08f, 300, 140) >= before);
        float released = backdrop.frame(Protocol.GESTURE_HOME, .08f, 300, 140);
        assertEquals(released, backdrop.window(true, .08f, 300, 140), 0);
        assertEquals(1, backdrop.window(true, 1, 1080, 140), 0);
    }
    @Test public void mergedOrTransferredOwnerKeepsAnIndependentNumericSnapshot() {
        var previous = new GestureBackdrop();
        previous.window(false, 1, 1080, 140);
        float before = previous.window(false, .05f, 280, 140);
        var merged = new GestureBackdrop(); merged.inherit(previous);
        previous.clear();
        assertEquals(before, merged.strength(), 0);
        assertEquals(before, merged.window(true, .05f, 280, 140), 0);
        assertEquals(1, merged.window(true, 1, 1080, 140), 0);
        merged.clear(); assertFalse(merged.initialized()); assertEquals(0, merged.strength(), 0);
    }
    @Test public void appliedBlurFadesAcrossActualWindowAndGestureSettlementAtEveryRefreshRate() {
        float[] source = {0,0,1080,1920}, icon = {80,1600,220,1740};
        for (int hz : new int[]{60,90,120}) {
            var window = new dev.ioncher.bridge.WindowTrajectory(source,icon,false,null);
            var blur = new GestureBackdrop();
            assertEquals(1, blur.window(false,1,1080,140),0);
            float previous = 1;
            for (int i=1;i<=Math.ceil(.260*hz);i++) {
                window.step(1.0/hz);
                float size = (float)Math.min(window.value(2)-window.value(0),window.value(3)-window.value(1));
                float opacity = dev.ioncher.bridge.NativeMotion.reveal(blur.window(false,window.depth(),size,140),0,1);
                assertTrue(opacity >= 0 && opacity <= previous);
                assertTrue("Applied window blur dropped in too few frames", previous-opacity < .14*60/hz);
                previous = opacity;
            }
            assertEquals(0, previous, 0);
            for (float speed : new float[]{0,3,8}) {
                var gesture = new RecentsMotionState(source,null);
                gesture.drag(.4f,0,1_000_000_000L);
                var backdrop = new GestureBackdrop();
                float size = (float)(gesture.pose[4]-gesture.pose[0]);
                assertEquals(1,backdrop.frame(Protocol.GESTURE_DRAG,.4f,size,140),0);
                assertEquals(1,backdrop.frame(Protocol.GESTURE_HOME,.4f,size,140),0);
                long duration = gesture.close(icon,speed);
                previous = 1;
                for (int i=1;i<=Math.ceil(duration/1000.0*hz);i++) {
                    gesture.closeFrame(i/(double)hz);
                    size=(float)Math.min(gesture.pose[4]-gesture.pose[0],gesture.pose[6]-gesture.pose[2]);
                    float opacity=dev.ioncher.bridge.NativeMotion.reveal(
                        backdrop.frame(Protocol.GESTURE_HOME,(float)gesture.pose[10],size,140),0,1);
                    assertTrue(opacity>=0 && opacity<=previous);
                    assertTrue("Applied gesture blur dropped in too few frames",previous-opacity < .25*60/hz);
                    previous=opacity;
                }
                assertEquals(0,previous,0);
            }
        }
    }
    private static int layer(int destination, boolean joined) {
        var backdrop = new GestureBackdrop();
        backdrop.frame(destination, .3f, 1000, 140, joined);
        return backdrop.layer();
    }
    @Test public void blurCoversDesktopButNotOverviewCards() {
        assertEquals(1, layer(Protocol.GESTURE_DRAG, false));
        assertEquals(1, layer(Protocol.GESTURE_HOME, false));
        assertEquals(-1, layer(Protocol.GESTURE_RECENTS, false));
        assertEquals(-1, layer(Protocol.GESTURE_CANCEL, false));
        assertEquals(1, layer(Protocol.GESTURE_CANCEL, true));
    }
}
