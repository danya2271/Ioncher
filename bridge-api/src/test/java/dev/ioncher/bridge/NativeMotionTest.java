package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeMotionTest {
    private static final float[] SOURCE_ICON = {0, 80, 1080, 1820, 50, 1850, 150, 1950};

    @Test public void openingAndClosingShareExactEndpointsAndReverseGeometry() {
        float[] opening = new float[7], closing = new float[7];
        NativeMotion.window(SOURCE_ICON, true, 0, opening);
        assertArrayEquals(new float[]{50, 1850, 150, 1950},
            new float[]{opening[0], opening[1], opening[2], opening[3]}, 0);
        NativeMotion.window(SOURCE_ICON, true, 1, opening);
        assertArrayEquals(new float[]{0, 80, 1080, 1820},
            new float[]{opening[0], opening[1], opening[2], opening[3]}, 0);
        for (int i = 0; i <= 100; i++) {
            float t = i / 100f;
            NativeMotion.window(SOURCE_ICON, true, t, opening);
            NativeMotion.window(SOURCE_ICON, false, 1 - t, closing);
            assertArrayEquals(new float[]{opening[0], opening[1], opening[2], opening[3]},
                new float[]{closing[0], closing[1], closing[2], closing[3]}, .002f);
        }
    }

    @Test public void coverPosePreservesAspectAndExactScreenEdges() {
        float[] pose = new float[7];
        NativeMotion.pose(1080, 1740, 50, 1850, 150, 1950, pose);
        assertTrue(pose[0] > 0);
        assertEquals(50, pose[1] + pose[3] * pose[0], .002f);
        assertEquals(150, pose[1] + pose[5] * pose[0], .002f);
        assertEquals(1850, pose[2] + pose[4] * pose[0], .002f);
        assertEquals(1950, pose[2] + pose[6] * pose[0], .002f);
    }

    @Test public void fingerTrackingKeepsWindowAspectAndMovesItsLowerEdge() {
        float[] input = {0, 80, 1080, 1820, 100, 200, 500, 800};
        float[] output = new float[4];
        NativeMotion.rect(input, .4f, true, .1f, output);
        assertEquals((1080f / 1740), (output[2] - output[0]) / (output[3] - output[1]), .001f);
        assertEquals(1820 - 1740 * .55f * .4f, output[3], .002f);
    }

    @Test public void malformedInputsAreRejectedBeforeJniOrFallback() {
        assertThrows(IllegalArgumentException.class, () -> NativeMotion.window(null, true, 0, new float[7]));
        assertThrows(IllegalArgumentException.class, () -> NativeMotion.window(SOURCE_ICON, true,
            Double.NaN, new float[7]));
        assertThrows(IllegalArgumentException.class, () -> NativeMotion.pose(0, 100, 0, 0, 100, 100, new float[7]));
        assertThrows(IllegalArgumentException.class, () -> NativeMotion.rect(
            new float[8], .5f, false, 0, new float[4]));
        assertThrows(IllegalArgumentException.class, () -> NativeMotion.settle(.5f, Float.POSITIVE_INFINITY));
    }

    @Test public void batchHomeAndTaskSelectionKeepExactGeometryAndDepthEndpoints() {
        float[] geometry = {
            0, 80, 1080, 1820, 130, 280, 950, 1680, 50, 1850, 150, 1950,
            0, 80, 1080, 1820, 1210, 280, 2030, 1680, 0, 80, 1080, 1820
        };
        float[] frame = new float[14];
        NativeMotion.recentsFrame(geometry, 2, 1, Protocol.GESTURE_HOME, 0, 0, .53f, .41f, frame);
        assertArrayEquals(new float[]{50, 1850, 150, 1950},
            new float[]{frame[0], frame[1], frame[2], frame[3]}, 0);
        assertEquals(0, frame[4], 0); assertEquals(0, frame[12], 0); assertEquals(0, frame[13], 0);
        // Only the selected task is allowed to expand to its source rectangle.
        System.arraycopy(geometry, 0, geometry, 8, 4);
        for (int i = 0; i <= 120; i++) {
            NativeMotion.recentsFrame(geometry, 2, i / 120f, Protocol.GESTURE_CANCEL,
                0, .1f, 1, 1, frame);
            assertEquals(1210, frame[6], 0);
            assertEquals(280, frame[7], 0);
            assertEquals(2030, frame[8], 0);
            assertEquals(1680, frame[9], 0);
        }
        assertArrayEquals(new float[]{0, 80, 1080, 1820},
            new float[]{frame[0], frame[1], frame[2], frame[3]}, 0);
        assertEquals(0, frame[10], 0); assertEquals(1, frame[4], 0);
        assertEquals(0, frame[12], 0); assertEquals(0, frame[13], 0);
    }

    @Test public void batchRejectsEntireInvalidInputBeforeWritingOutput() {
        float[] g = {0, 80, 1080, 1820, 130, 280, 950, 1680, 50, 1850, 150, 1950};
        float[] frame = new float[8];
        java.util.Arrays.fill(frame, 37);
        float[] expected = frame.clone();
        assertThrows(IllegalArgumentException.class, () ->
            NativeMotion.recentsFrame(g, 1, .5f, 4, 0, 0, 0, 0, frame));
        assertThrows(IllegalArgumentException.class, () ->
            NativeMotion.recentsFrame(g, 1, .5f, 1, 1, 0, 0, 0, frame));
        g[11] = Float.NaN;
        assertThrows(IllegalArgumentException.class, () ->
            NativeMotion.recentsFrame(g, 1, .5f, 1, 0, 0, 0, 0, frame));
        assertArrayEquals(expected, frame, 0);
    }

    @Test public void poisonedOrStaleGestureStateCannotCommitHome() {
        double[] state = new double[15];
        NativeMotion.gestureBegin(state, 500, 2390, 1000, 2400, 20);
        NativeMotion.gestureMove(state, 500, 1800, 1200);
        assertEquals(Protocol.GESTURE_CANCEL, NativeMotion.gestureEnd(state, 500, 1800, 1100, false));
        state[8] = Double.NaN;
        assertThrows(IllegalArgumentException.class, () ->
            NativeMotion.gestureMove(state, 500, 1700, 1300));
        assertThrows(IllegalArgumentException.class, () ->
            NativeMotion.gestureBegin(state, 500, 2390, 1000, Float.POSITIVE_INFINITY, 20));
    }
}
