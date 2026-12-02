package dev.ioncher.launcher.motion;

import org.junit.Test;
import static org.junit.Assert.*;

public class SurfaceGeometryTest {
    private final MotionRect source = new MotionRect(0, 96, 1080, 2412);
    private final MotionRect card = new MotionRect(140, 320, 940, 1980);
    private final MotionRect icon = new MotionRect(780, 2080, 940, 2240);

    @Test public void cropMapsEveryFrameToItsDestinationWithoutStretching() {
        for (int i = 0; i <= 100; i++) {
            var frame = SurfaceGeometry.INSTANCE.between(source, icon, i / 100f, true);
            var pose = SurfaceGeometry.INSTANCE.fit(source.getWidth(), source.getHeight(), frame);
            float scale = pose.getScale();
            assertTrue(scale > 0);
            assertEquals(frame.getLeft(), pose.getX() + pose.getCropLeft() * scale, .002f);
            assertEquals(frame.getRight(), pose.getX() + pose.getCropRight() * scale, .002f);
            assertEquals(frame.getTop(), pose.getY() + pose.getCropTop() * scale, .002f);
            assertEquals(frame.getBottom(), pose.getY() + pose.getCropBottom() * scale, .002f);
            assertTrue(pose.getCropLeft() >= 0 && pose.getCropRight() <= source.getWidth());
            assertTrue(pose.getCropTop() >= 0 && pose.getCropBottom() <= source.getHeight());
        }
    }
    @Test public void releaseAtAnyDragPositionPreservesThePresentedFrame() {
        for (int i = 0; i <= 100; i++) {
            var track = new SurfaceTrack(source);
            var shown = track.drag(card, i / 100f);
            track.beginSettlement();
            assertRect(shown, track.settle(icon, 0, true));
            assertRect(icon, track.settle(icon, 1, true));
        }
    }
    @Test public void cancelAndRetargetStartAtTheActualIntermediateFrame() {
        var track = new SurfaceTrack(source);
        track.drag(card, .43f);
        track.beginSettlement();
        var shown = track.settle(icon, .31f, true);
        track.beginSettlement();
        assertRect(shown, track.settle(source, 0, false));
        assertRect(source, track.settle(source, 1, false));
    }
    @Test public void portraitAndLandscapeWindowsStayWithinSourceCrop() {
        for (var size : new float[][] {{1080, 2412}, {2412, 1080}, {800, 800}}) {
            var pose = SurfaceGeometry.INSTANCE.fit(size[0], size[1], icon);
            assertEquals(pose.getCropRight() - pose.getCropLeft(),
                pose.getCropBottom() - pose.getCropTop(), .002f);
        }
    }
    private static void assertRect(MotionRect expected, MotionRect actual) {
        assertEquals(expected.getLeft(), actual.getLeft(), .001f);
        assertEquals(expected.getTop(), actual.getTop(), .001f);
        assertEquals(expected.getRight(), actual.getRight(), .001f);
        assertEquals(expected.getBottom(), actual.getBottom(), .001f);
    }
}
