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
    @Test public void draggingBeyondOverviewThresholdKeepsMovingAndTracksHorizontalFinger() {
        var track = new SurfaceTrack(source);
        var a = track.dragFollowing(card, .65f, 0f);
        var b = track.dragFollowing(card, .8f, 0f);
        assertTrue("Surface stopped following finger above .65", b.getWidth() < a.getWidth());
        var c = track.dragFollowing(card, .8f, .1f);
        assertEquals(source.getHeight() * .035f, c.getLeft() - b.getLeft(), .002f);
        assertEquals(b.getWidth(), c.getWidth(), .002f);
        track.beginSettlement();
        assertRect(c, track.settle(source, 0f, false));
        assertRect(source, track.settle(source, 1f, false));
    }
    @Test public void dragBottomFollowsFingerRatherThanAStationaryOverviewCenter() {
        var track = new SurfaceTrack(source);
        var first = track.dragFollowing(card, .2f, 0f);
        var next = track.dragFollowing(card, .4f, 0f);
        assertEquals(source.getHeight() * .55f * .2f,
            first.getBottom() - next.getBottom(), .002f);
        assertTrue(next.getTop() > source.getTop());
        assertEquals(source.getWidth() / source.getHeight(),
            next.getWidth() / next.getHeight(), .0001f);
        track.beginSettlement();
        assertRect(next, track.settle(card, 0f, false));
        assertRect(card, track.settle(card, 1f, false));
    }
    @Test public void openingAndClosingShareTheSameScreenSpaceGeometry() {
        for (int i = 0; i <= 100; i++) {
            float p = i / 100f;
            MotionRect opening = SurfaceGeometry.INSTANCE.between(icon, source, p, false);
            MotionRect closing = SurfaceGeometry.INSTANCE.between(source, icon, 1f - p, false);
            assertRect(opening, closing);
            SurfacePose pose = SurfaceGeometry.INSTANCE.fit(source.getWidth(), source.getHeight(), opening);
            assertEquals(opening.getTop(), pose.getY() + pose.getCropTop() * pose.getScale(), .002f);
        }
        SurfacePose full = SurfaceGeometry.INSTANCE.fit(source.getWidth(), source.getHeight(), source);
        assertEquals(1f, full.getScale(), 0f);
        assertEquals(96f, full.getY(), 0f);
    }
    private static void assertRect(MotionRect expected, MotionRect actual) {
        assertEquals(expected.getLeft(), actual.getLeft(), .001f);
        assertEquals(expected.getTop(), actual.getTop(), .001f);
        assertEquals(expected.getRight(), actual.getRight(), .001f);
        assertEquals(expected.getBottom(), actual.getBottom(), .001f);
    }
}
