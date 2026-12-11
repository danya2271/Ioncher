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
    @Test public void brakeKeepsTheCurrentPoseThenComesToRest() {
        double[] pose = {50,800,100,3200,900,-500,1740,-400,1,0,.7,-2,20,0};
        var brake = new MotionBrake(pose, .9f, .34f, -1.8f, -1.1f);
        double[] first = brake.sample(0).clone(), middle = brake.sample(.032).clone();
        for (int i = 0; i < 7; i++) {
            assertEquals(pose[2*i], first[3*i], 0);
            assertEquals(pose[2*i+1], first[3*i+1], 1e-9);
        }
        assertEquals(.34f, first[21], 0);
        assertEquals(-1.1f, first[22], 1e-9);
        assertTrue(middle[21] < first[21]);
        assertTrue(Math.abs(middle[22]) < Math.abs(first[22]));
        double[] last = brake.sample(.064).clone();
        assertArrayEquals(last, brake.sample(.2), 0);
        for (int i = 1; i < last.length; i += 3) assertEquals(0, last[i], 0);
    }
    @Test public void brakeBoundsEvenExtremeMomentumAndNeverInvertsWindow() {
        double[] pose = {100,100000,100,100000,102,-100000,102,-100000,.05,-100000,.9,100000,20,-100000};
        var brake = new MotionBrake(pose, .01f, .38f, -100000, 100000);
        for (int t=0; t<=64; t++) {
            double[] sample = brake.sample(t / 1000.0);
            assertTrue(sample[6] - sample[0] >= 1);
            assertTrue(sample[9] - sample[3] >= 1);
            assertTrue(sample[12] >= 0 && sample[12] <= 1);
            assertTrue(sample[21] >= 0 && sample[21] <= AnimationSettings.MAX_INSET);
            assertTrue(sample[24] >= 0 && sample[24] <= 1);
        }
        assertThrows(IllegalArgumentException.class, () -> brake.sample(Double.NaN));
    }
}
