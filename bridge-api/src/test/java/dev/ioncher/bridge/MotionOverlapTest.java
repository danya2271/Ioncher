package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class MotionOverlapTest {
    @Test public void overlapKeepsVelocityAtBothEndsAndDoesNotExtendTheClose() {
        float[] app = {0, 0, 1080, 2400}, icon = {80, 1900, 220, 2040};
        for (double interruptedAt : new double[]{.020, .110, .190, .310}) {
            var opening = new WindowTrajectory(app, icon, true, null);
            opening.advanceTo(interruptedAt);
            double[] start = opening.snapshot();
            float inset = opening.wallpaperInset(), speed = opening.wallpaperVelocity();
            var returning = new WindowTrajectory(app, icon, false, start, inset, speed, true);
            var incoming = new WindowTrajectory(app, icon, false, start, inset);
            double[] first = returning.snapshot();
            for (int i = 0; i < 8; i++) assertEquals(start[i], first[i], 1e-6);
            for (int i = 8; i < 14; i += 2) assertEquals(start[i], first[i], 1e-6);
            assertEquals(start[11], first[11], 1e-6);
            assertEquals(inset, returning.wallpaperInset(), 0);
            assertEquals(speed, returning.wallpaperVelocity(), 1e-6);
            returning.advanceTo(.001);
            assertTrue(returning.value(2) > start[4]);
            assertTrue(returning.wallpaperInset() > inset);
            returning.advanceTo(MotionOverlap.SECONDS - 1e-7);
            incoming.advanceTo(MotionOverlap.SECONDS - 1e-7);
            assertEquals(incoming.value(2), returning.value(2), 1e-6);
            assertEquals(incoming.snapshot()[5], returning.snapshot()[5], .1);
            assertEquals(incoming.wallpaperVelocity(), returning.wallpaperVelocity(), .0001);
            returning.advanceTo(returning.durationMillis() / 1000.0);
            assertTrue(returning.settled());
            assertEquals(icon[0], returning.value(0), 0);
            assertEquals(0f, returning.wallpaperInset(), 0);
            assertEquals(0f, returning.depth(), 0);
        }
    }

    @Test public void gestureMixesTheAlreadyMovingZoomIntoTheOtherAmplitude() {
        double[] pose = {0, 0, 0, -800, 1080, 0, 2400, 0, 1, 0, .7, 2, 0, 0};
        MotionOverlap overlap = MotionOverlap.gesture(pose, .7f, .34f, 2f, 1f);
        double[] newDriver = {50, 8, 50, 200, 9, 200, 880, 0, 880, 1800, 0, 1800,
            1, 0, 1, .5, 0, .5, 0, 0, 0, .28f, -.4, 0, 1, 0, 0};
        for (int i = 0; i <= 64; i++) {
            double[] frame = newDriver.clone();
            overlap.apply(i / 1000.0, frame);
            assertTrue(frame[21] >= .28f && frame[21] <= .40f);
            if (i == 0) {
                assertEquals(-800, frame[4], 1e-6);
                assertEquals(.34f, frame[21], 0);
                assertEquals(1, frame[22], 1e-6);
            }
            if (i == 64) assertArrayEquals(newDriver, frame, 0);
        }
    }
}
