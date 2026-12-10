package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class BackdropMotionTest {
    private static final float[] SOURCE = {0, 0, 1080, 2400}, ICON = {80, 1900, 220, 2040};

    @Test public void windowBackdropOpensAndClosesWithTheSameFullDurationCurve() {
        double openTime = AnimationSettings.DEFAULT.duration(WindowTrajectory.OPEN_MILLIS) / 1000.0;
        double closeTime = AnimationSettings.DEFAULT.duration(WindowTrajectory.CLOSE_MILLIS) / 1000.0;
        for (int hz : new int[]{60, 90, 120}) {
            var open = new WindowTrajectory(SOURCE, ICON, true, null);
            var close = new WindowTrajectory(SOURCE, ICON, false, null);
            int frames = (int) Math.ceil(openTime * hz);
            float previous = 0;
            assertEquals(open.depth(), 1f - close.depth(), 0);
            assertEquals(.34f, close.wallpaperInset(), 0);
            assertEquals(0f, open.wallpaperInset(), 0);
            for (int i = 1; i <= frames; i++) {
                // Both zoom amplitudes follow the same full-duration opacity curve.
                double fraction = 1.0 / frames;
                open.step(openTime * fraction);
                close.step(closeTime * fraction);
                assertTrue(open.depth() >= previous);
                assertEquals(1f, open.depth() + close.depth(), .000001f);
                assertEquals(.4f * open.depth(), open.wallpaperInset(), .000001f);
                assertEquals(.34f * close.depth(), close.wallpaperInset(), .000001f);
                assertTrue("Too much blur change in a frame", open.depth() - previous <= 2f / frames + .000001f);
                assertEquals(1 - Math.pow(1 - i / (double) frames, 2), open.depth(), .000001);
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
            assertEquals(.4f, open.wallpaperInset(), 0);
            assertEquals(0f, close.wallpaperInset(), 0);
        }
    }

    @Test public void interruptionAndMergedOwnerRestartFromThePresentedBackdrop() {
        var open = new WindowTrajectory(SOURCE, ICON, true, null);
        open.step(open.durationMillis() / 2000.0);
        var reverse = new WindowTrajectory(SOURCE, ICON, false, open.snapshot(), open.wallpaperInset());
        var merged = new WindowTrajectory(SOURCE, ICON, false, null);
        merged.inheritDepth(open);
        assertEquals(.75f, open.depth(), 0);
        assertEquals(open.depth(), reverse.depth(), 0);
        assertEquals(open.depth(), merged.depth(), 0);
        assertEquals(.3f, reverse.wallpaperInset(), .000001f);
        assertEquals(.3f, merged.wallpaperInset(), .000001f);
        reverse.step(reverse.durationMillis() / 2000.0);
        merged.step(merged.durationMillis() / 2000.0);
        assertEquals(.1875f, reverse.depth(), 0);
        assertEquals(reverse.depth(), merged.depth(), 0);
        var reopen = new WindowTrajectory(SOURCE, ICON, true, reverse.snapshot(), reverse.wallpaperInset());
        assertEquals(.1875f, reopen.depth(), 0);
        assertEquals(.075f, reopen.wallpaperInset(), .000001f);
        reopen.step(open.durationMillis() / 2000.0);
        assertEquals(.796875f, reopen.depth(), 0);
        assertEquals(.31875f, reopen.wallpaperInset(), .000001f);
        reopen.step(open.durationMillis() / 2000.0);
        assertEquals(1f, reopen.depth(), 0);
    }
}
