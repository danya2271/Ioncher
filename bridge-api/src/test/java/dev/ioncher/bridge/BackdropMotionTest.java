package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class BackdropMotionTest {
    private static final float[] SOURCE = {0, 0, 1080, 2400}, ICON = {80, 1900, 220, 2040};

    @Test public void windowBackdropOpensAndClosesWithTheSameFullDurationCurve() {
        double openTime = WindowTrajectory.OPEN_MILLIS / 1000.0;
        double closeTime = WindowTrajectory.CLOSE_MILLIS / 1000.0;
        for (int hz : new int[]{60, 90, 120}) {
            var open = new WindowTrajectory(SOURCE, ICON, true, null);
            var close = new WindowTrajectory(SOURCE, ICON, false, null);
            int frames = (int) Math.ceil(openTime * hz);
            float previous = 0;
            assertEquals(open.depth(), 1f - close.depth(), 0);
            for (int i = 1; i <= frames; i++) {
                // Compare equal fractions of each duration. The window geometry is not symmetric.
                double fraction = 1.0 / frames;
                open.step(openTime * fraction);
                close.step(closeTime * fraction);
                assertTrue(open.depth() >= previous);
                assertEquals(1f, open.depth() + close.depth(), .000001f);
                assertTrue("Too much blur change in a frame", open.depth() - previous < .09 * 60 / hz);
                if (i < frames) {
                    assertFalse(open.settled());
                    assertFalse(close.settled());
                    assertTrue(open.depth() < 1f);
                    assertTrue(close.depth() > 0f);
                }
                previous = open.depth();
            }
            open.step(.001);
            close.step(.001);
            assertTrue(open.settled());
            assertTrue(close.settled());
            assertEquals(1f, open.depth(), 0);
            assertEquals(0f, close.depth(), 0);
        }
    }

    @Test public void interruptionAndMergedOwnerRestartFromThePresentedBackdrop() {
        var open = new WindowTrajectory(SOURCE, ICON, true, null);
        open.step(.19);
        var reverse = new WindowTrajectory(SOURCE, ICON, false, open.snapshot());
        var merged = new WindowTrajectory(SOURCE, ICON, false, null);
        merged.inheritDepth(open);
        assertEquals(.5f, open.depth(), 0);
        assertEquals(open.depth(), reverse.depth(), 0);
        assertEquals(open.depth(), merged.depth(), 0);
        reverse.step(.13);
        merged.step(.13);
        assertEquals(.25f, reverse.depth(), 0);
        assertEquals(reverse.depth(), merged.depth(), 0);
        var reopen = new WindowTrajectory(SOURCE, ICON, true, reverse.snapshot());
        assertEquals(.25f, reopen.depth(), 0);
        reopen.step(.19);
        assertEquals(.625f, reopen.depth(), 0);
        reopen.step(.19);
        assertEquals(1f, reopen.depth(), 0);
    }
}
