package dev.ioncher.launcher.motion;

import org.junit.Test;
import static org.junit.Assert.*;

public class GestureMotionStateTest {
    private final MotionRect source = new MotionRect(0, 0, 1080, 2400);
    private final MotionRect icon = new MotionRect(60, 2000, 200, 2140);
    @Test public void extremePinchingVelocityCannotInvertTheReturningWindow() {
        MotionRect tiny = new MotionRect(100, 200, 120, 230);
        var gesture = new GestureMotionState(new double[]{100, 100000, 200, 100000,
            120, -100000, 230, -100000, 1, 0, .5, 0, 6, 0});
        gesture.beginClose(tiny, 1, .5f, 6,
            new double[]{100000, 100000, -100000, -100000, 0, 0, 0}, icon);
        for (int i = 0; i <= 340; i++) {
            double[] frame = gesture.close(i / 1000.0);
            assertTrue("Closing width inverted", frame[6] - frame[0] >= 1);
            assertTrue("Closing height inverted", frame[9] - frame[3] >= 1);
        }
        assertEquals(icon.getLeft(), gesture.close(.34)[0], 0);
    }
    @Test public void launchPoseSurvivesDragAndClosureAtEveryRefreshRate() {
        for (double stage : new double[]{.025, .06, .12, .24}) {
            var opening = new WindowMotionState(source, icon, true, null);
            opening.step(stage);
            MotionRect b = opening.getBounds();
            double[] pose = {b.getLeft(), -400, b.getTop(), -500, b.getRight(), 400, b.getBottom(), 500,
                opening.getAlpha(), 0, opening.getDepth(), 1, opening.getRadius(), 0};
            var gesture = new GestureMotionState(pose);
            assertEquals(b, gesture.drag(source, source, 0));
            for (int sample = 0; sample <= 100; sample++) {
                float p = sample / 100f;
                var normal = SurfaceGeometry.INSTANCE.followFinger(source, source, p, 0);
                var moved = gesture.drag(source, normal, p);
                assertTrue(moved.getWidth() >= 1);
                assertTrue(moved.getHeight() >= 1);
            }
            double[] velocity = {-400, -500, 400, 500, 0, 1, 0};
            gesture.beginClose(b, opening.getAlpha(), opening.getDepth(), opening.getRadius(), velocity, icon);
            double[] initial = gesture.close(0).clone();
            assertEquals(b.getLeft(), initial[0], 0);
            assertEquals(b.getTop(), initial[3], 0);
            assertEquals(opening.getDepth(), initial[15], 0);
            assertEquals(-400, initial[1], 1e-9);
            assertTrue("Reversal discarded opening momentum", gesture.close(.00001)[0] < initial[0]);
            for (double hz : new double[]{60, 90, 120}) {
                for (int frame = 0; frame / hz < .34; frame++) {
                    double[] output = gesture.close(frame / hz);
                    assertTrue(output[6] - output[0] > 0);
                    assertTrue(output[9] - output[3] > 0);
                }
            }
            double[] end = gesture.close(.34);
            assertEquals(icon.getLeft(), end[0], 0);
            assertEquals(icon.getTop(), end[3], 0);
            assertEquals(icon.getRight(), end[6], 0);
            assertEquals(icon.getBottom(), end[9], 0);
            assertEquals(0, end[15], 0);
            assertEquals(0, end[1], 0);
        }
    }
}
