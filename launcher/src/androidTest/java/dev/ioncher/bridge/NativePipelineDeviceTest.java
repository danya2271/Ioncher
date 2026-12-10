package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NativePipelineDeviceTest {
    @Test public void cubicWindowsMatchReferenceAndKeepOnlyBoundedVelocity() {
        assertTrue(NativeMotion.available());
        double[] initial = {1, -1.3, 0, 500, 900, 100, 100, 0, 900};
        double[] actual = new double[9], reference = new double[9];
        for (double duration : new double[]{.14, .26, .38}) {
            for (int i = 0; i <= 120; i++) {
                double time = i * duration / 120;
                NativeMotion.cubicFrame(initial, time, duration, actual);
                NativeMotion.cubicFrameJava(initial, time, duration, reference);
                assertArrayEquals(reference, actual, .0000001);
            }
        }
        NativeMotion.cubicFrame(initial, 0, .26, actual);
        assertEquals(initial[0], actual[0], 0);
        assertEquals(initial[1], actual[1], .000001);
        assertEquals(0, actual[4], 0);
        assertTrue(NativeMotion.available());
    }
    @Test public void nativeRetargetCarriesSpeedAndMatchesReferenceAtAllRefreshRates() {
        assertTrue(NativeMotion.available());
        for (double hz : new double[]{60, 90, 120}) {
            double[] nativeState = {0, 0, 1, 100, 0, 1000};
            double[] reference = nativeState.clone();
            for (int i = 0; i < 36; i++) {
                if (i == 12) { nativeState[2] = reference[2] = 0; nativeState[5] = reference[5] = 50; }
                NativeMotion.springStep(nativeState, 1 / hz, 3.5);
                NativeMotion.springStepJava(reference, 1 / hz, 3.5);
                assertArrayEquals(reference, nativeState, .0000001);
            }
        }
        assertTrue("Spring JNI silently fell back", NativeMotion.available());
    }
    @Test public void batchedFramesMatchReferenceForOneTwoAndThirtyTwoTasks() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        for (int count : new int[]{1, 2, 32}) {
            float[] g = new float[count * 12];
            for (int i = 0; i < count; i++) {
                int k = i * 12;
                float offset = i * 400;
                float[] task = {0, 80, 1080, 2340, 130 + offset, 280, 950 + offset, 1680,
                    50 + offset, 1850, 150 + offset, 1950};
                System.arraycopy(task, 0, g, k, 12);
            }
            float[] actual = new float[count * 6 + 2], expected = actual.clone();
            for (int destination = 0; destination <= 3; destination++) {
                for (float horizontal : new float[]{-1, 0, 1}) {
                    for (int sample = 0; sample <= 120; sample++) {
                        float p = sample / 120f;
                        NativeMotion.recentsFrame(g, count, p, destination, count - 1,
                            horizontal, .53f, .41f, actual);
                        NativeMotion.recentsFrameJava(g, count, p, destination, count - 1,
                            horizontal, .53f, .41f, expected);
                        assertArrayEquals("Batch " + count + "/" + destination + "/" + sample,
                            expected, actual, .008f);
                    }
                }
            }
        }
        assertTrue("JNI entry point fell back to Java", NativeMotion.available());
    }

    @Test public void nativeGestureStateMatchesReferenceAndCanContinueAcrossBackends() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        for (boolean paused : new boolean[]{false, true}) {
            double[] actual = new double[15], expected = new double[15];
            NativeMotion.gestureBegin(actual, 500, 2390, 1000, 2400, 20);
            NativeMotion.gestureBeginJava(expected, 500, 2390, 1000, 2400, 20);
            for (int i = 1; i <= 20; i++) {
                float x = 500 + i * 2, y = 2390 - i * 30;
                NativeMotion.gestureMove(actual, x, y, 1000 + i * 10);
                NativeMotion.gestureMoveJava(expected, x, y, 1000 + i * 10);
                assertArrayEquals("Gesture sample " + i, expected, actual, .0000001);
            }
            long up = paused ? 1450 : 1210;
            assertEquals(NativeMotion.gestureEndJava(expected, 540, 1790, up, false),
                NativeMotion.gestureEnd(actual, 540, 1790, up, false));
            assertArrayEquals(expected, actual, .0000001);
        }
        // A Java-produced in-flight sample can be resumed by JNI and vice versa.
        double[] state = new double[15], reference = new double[15];
        NativeMotion.gestureBegin(state, 500, 2390, 1000, 2400, 20);
        NativeMotion.gestureBeginJava(reference, 500, 2390, 1000, 2400, 20);
        NativeMotion.gestureMoveJava(state, 500, 2000, 1100);
        NativeMotion.gestureMoveJava(reference, 500, 2000, 1100);
        NativeMotion.gestureMove(state, 500, 1800, 1200);
        NativeMotion.gestureMoveJava(reference, 500, 1800, 1200);
        assertArrayEquals(reference, state, .0000001);
        assertTrue("JNI entry point fell back to Java", NativeMotion.available());
    }

    @Test public void timingArcAndOverviewUseNativeEntryPointsAndMatchReference() {
        assertTrue(NativeMotion.available());
        float[] geometry = {0, 80, 1080, 2340, 50, 1850, 150, 1950};
        float[] actual = new float[4], expected = new float[4];
        for (int i = 0; i <= 120; i++) {
            float p = i / 120f;
            NativeMotion.between(geometry, p, true, actual);
            NativeMotion.betweenJava(geometry, p, true, expected);
            assertArrayEquals(expected, actual, .003f);
            assertEquals(NativeMotion.bezierJava(p, .18f, .78f, .22f, 1),
                NativeMotion.bezier(p, .18f, .78f, .22f, 1), .000001f);
            float t = Math.max(0, Math.min(1, (p - .15f) / .7f));
            assertEquals(t * t * (3 - 2 * t), NativeMotion.reveal(p, .15f, .85f), .000001f);
        }
        NativeMotion.overview(geometry, actual);
        NativeMotion.overviewJava(geometry, expected);
        assertArrayEquals(expected, actual, .003f);
        assertTrue("JNI entry point fell back to Java", NativeMotion.available());
    }
}
