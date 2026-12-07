package dev.ioncher.launcher.motion;

import org.junit.Test;
import static org.junit.Assert.*;

public class MotionTimingTest {
    @Test public void closingIsQuadraticAndShorterThanOld420msSettlement() {
        assertEquals(0f, MotionTiming.INSTANCE.closeWindow(0), 0f);
        assertEquals(.75f, MotionTiming.INSTANCE.closeWindow(.5f), 0f);
        assertEquals(1f, MotionTiming.INSTANCE.closeWindow(1), 0f);
        assertEquals(340L, WindowMotionState.CLOSE_MILLIS);
        assertTrue(WindowMotionState.CLOSE_MILLIS < 420);
    }
    @Test public void windowCurveStartsFromRestAndUsesItsWholeDuration() {
        assertEquals(0f, MotionTiming.INSTANCE.window(0f), 0f);
        assertEquals(1f, MotionTiming.INSTANCE.window(1f), 0f);
        assertTrue(MotionTiming.INSTANCE.window(.01f) < .005f);
        assertTrue(MotionTiming.INSTANCE.window(.2f) < .5f);
        assertTrue(MotionTiming.INSTANCE.window(.8f) < .995f);
        float last = 0f;
        for (int i = 0; i <= 1000; i++) {
            float p = MotionTiming.INSTANCE.window(i / 1000f);
            assertTrue(p >= last && p <= 1f);
            last = p;
        }
    }
    @Test public void emphasizedStartsQuicklyAndEndsWithoutAJump() {
        assertEquals(0f, MotionTiming.INSTANCE.emphasized(0f), 0f);
        assertEquals(1f, MotionTiming.INSTANCE.emphasized(1f), 0f);
        assertTrue(MotionTiming.INSTANCE.emphasized(.2f) > .55f);
        assertTrue(MotionTiming.INSTANCE.emphasized(.8f) > .98f);
        float before = 0f;
        for (int i = 0; i <= 1000; i++) {
            float value = MotionTiming.INSTANCE.emphasized(i / 1000f);
            assertTrue(value >= before && value <= 1f);
            before = value;
        }
        assertTrue((1f - MotionTiming.INSTANCE.emphasized(.999f)) / .001f < .02f);
    }
    @Test public void settlementPreservesReleaseSpeedAndNeverOvershoots() {
        for (float speed : new float[]{0f, .5f, 1f, 2f, 3f}) {
            assertEquals(0f, MotionTiming.INSTANCE.settle(0f, speed), 0f);
            assertEquals(1f, MotionTiming.INSTANCE.settle(1f, speed), 0f);
            assertEquals(speed, MotionTiming.INSTANCE.settle(.0001f, speed) / .0001f, .002f);
            float last = 0f;
            for (int i = 0; i <= 1000; i++) {
                float value = MotionTiming.INSTANCE.settle(i / 1000f, speed);
                assertTrue(value >= last - .000001f && value <= 1f);
                last = value;
            }
            assertTrue((1f - MotionTiming.INSTANCE.settle(.999f, speed)) / .001f < .01f);
        }
    }
    @Test public void overviewPreservesAspectAndCentersRegardlessOfSourceInsets() {
        MotionRect viewport = new MotionRect(0, 0, 1080, 2412);
        MotionRect source = new MotionRect(0, 96, 1080, 2340);
        MotionRect card = OverviewGeometry.INSTANCE.card(viewport, source);
        assertEquals(source.getWidth() / source.getHeight(), card.getWidth() / card.getHeight(), .0001f);
        assertEquals(540f, (card.getLeft() + card.getRight()) / 2f, .001f);
        assertTrue(card.getLeft() > 0 && card.getRight() < viewport.getRight());
        assertTrue(card.getTop() > 0 && card.getBottom() < viewport.getBottom());
    }
}
