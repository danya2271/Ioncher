package dev.ioncher.launcher.motion;

import dev.ioncher.bridge.AnimationSettings;
import org.junit.Test;
import static org.junit.Assert.*;

public class WindowMotionStateTest {
    private final MotionRect source = new MotionRect(0, 0, 1080, 2400);
    private final MotionRect icon = new MotionRect(60, 2000, 200, 2140);
    @Test public void contentBecomesOpaqueEarlyAndStaysOpaqueWhileClosing() {
        var launch = new WindowMotionState(source, icon, true, null);
        launch.step(.075);
        assertEquals(1f, launch.getAlpha(), 0f);
        assertTrue(launch.getDepth() < .7f);
        var close = new WindowMotionState(source, icon, false, null);
        close.step(AnimationSettings.DEFAULT.duration(WindowMotionState.CLOSE_MILLIS) / 2000.0);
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
        // The outgoing motion starts braking from its current speed, then heads HOME.
        float before = reverse.getBounds().getWidth();
        reverse.step(.004);
        assertTrue(reverse.getBounds().getWidth() > before);
        reverse.step(.060);
        assertTrue(reverse.getBounds().getWidth() < before);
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
    @Test public void openingHasNoTailBeyondConfiguredDuration() {
        var launch = new WindowMotionState(source, icon, true, null);
        launch.step(AnimationSettings.DEFAULT.duration(WindowMotionState.OPEN_MILLIS) / 1000.0);
        assertTrue(launch.settled());
        assertEquals(source, launch.getBounds());
        assertEquals(1f, launch.getAlpha(), 0);
    }
    @Test public void shellAppliedPoseWinsOverAheadOfCompositorLauncherState() {
        var ahead = new WindowMotionState(source,icon,true,null);ahead.step(.2);
        double[] snapshot={250,-100,400,-200,830,100,1430,200,.46,.2,.53,.4,24,-10};
        var adopted=new WindowMotionState(source,icon,true,ahead,snapshot);
        assertEquals(new MotionRect(250,400,830,1430),adopted.getBounds());
        assertEquals(.46f,adopted.getAlpha(),.000001f);
        assertEquals(.53f,adopted.getDepth(),.000001f);
        assertEquals(24,adopted.getRadius(),0);
        adopted.step(AnimationSettings.DEFAULT.duration(WindowMotionState.OPEN_MILLIS) / 1000.0);assertEquals(source,adopted.getBounds());
        snapshot[0]=999;assertEquals(source,adopted.getBounds());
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
