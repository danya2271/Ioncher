package dev.ioncher.launcher.motion;

import org.junit.Test;
import static org.junit.Assert.*;

public class WindowMotionStateTest {
    private final MotionRect source = new MotionRect(0, 0, 1080, 2400);
    private final MotionRect icon = new MotionRect(60, 2000, 200, 2140);
    @Test public void contentBecomesOpaqueEarlyAndStaysOpaqueWhileClosing() {
        var launch = new WindowMotionState(source, icon, true, null);
        launch.step(.06);
        assertEquals(1f, launch.getAlpha(), 0f);
        assertTrue(launch.getDepth() < .7f);
        var close = new WindowMotionState(source, icon, false, null);
        close.step(WindowMotionState.CLOSE_MILLIS / 2000.0);
        assertEquals(1f, close.getAlpha(), 0f);
        assertTrue(close.getBounds().getWidth() < source.getWidth() * .5f);
    }
    @Test public void reverseCarriesEveryVisualChannelAndVelocity() {
        var opening = new WindowMotionState(source, icon, true, null);
        opening.step(.12);
        var reverse = new WindowMotionState(source, icon, false, opening);
        assertEquals(opening.getBounds(), reverse.getBounds());
        assertEquals(opening.getAlpha(), reverse.getAlpha(), 0f);
        assertEquals(opening.getDepth(), reverse.getDepth(), 0f);
        assertEquals(opening.getRadius(), reverse.getRadius(), 0f);
        // Opposing launch momentum must not carry the window away from its HOME target.
        float before = reverse.getBounds().getWidth();
        reverse.step(.00001);
        assertTrue(reverse.getBounds().getWidth() <= before);
        reverse.step(.8);
        reverse.terminal();
        assertEquals(icon, reverse.getBounds());
        assertEquals(0f, reverse.getAlpha(), 0f);
        assertEquals(0f, reverse.getDepth(), 0f);
    }
    @Test public void concurrentTaskStateIsIndependentAndFrameRateInvariant() {
        var a = new WindowMotionState(source, icon, true, null);
        var b = new WindowMotionState(source, icon, false, null);
        var reference = new WindowMotionState(source, icon, true, null);
        for (int i = 0; i < 24; i++) a.step(1.0 / 120);
        reference.step(.2);
        assertEquals(reference.getBounds().getLeft(), a.getBounds().getLeft(), .001);
        assertEquals(source, b.getBounds());
        a.terminal();
        assertEquals(source, a.getBounds());
        assertEquals(1f, a.getAlpha(), 0f);
    }
    @Test public void openingHasNoInvisibleSpringTailBeyond380Millis() {
        var launch = new WindowMotionState(source, icon, true, null);
        launch.step(.38);
        assertTrue(launch.settled());
        assertEquals(source, launch.getBounds());
        assertEquals(1f, launch.getAlpha(), 0);
    }
    @Test public void repeatedRapidReversalsKeepContinuousValidGeometry() {
        for (double hz : new double[]{60, 90, 120}) {
            WindowMotionState state = new WindowMotionState(source, icon, true, null);
            for (int turn = 0; turn < 20; turn++) {
                for (int frame = 0; frame < 6; frame++) {
                    state.step(1 / hz);
                    assertTrue(state.getBounds().getWidth() > 1);
                    assertTrue(state.getBounds().getHeight() > 1);
                    assertTrue(Float.isFinite(state.getBounds().getTop()));
                }
                var next = new WindowMotionState(source, icon, turn % 2 != 0, state);
                assertEquals(state.getBounds(), next.getBounds());
                assertEquals(state.getAlpha(), next.getAlpha(), 0);
                state = next;
            }
        }
    }
}
