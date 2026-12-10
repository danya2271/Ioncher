package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** The hook APK must package its own native backend; launcher JNI is not shared. */
@RunWith(AndroidJUnit4.class)
public class NativeHookDeviceTest {
    @Test public void hookApkContainsWorkingNativeGestureBackend() {
        assertTrue("Hook JNI library unavailable", NativeMotion.available());
        double[] actual = new double[15], expected = new double[15];
        NativeMotion.gestureBegin(actual, 500, 2390, 1000, 2400, 20);
        NativeMotion.gestureBeginJava(expected, 500, 2390, 1000, 2400, 20);
        NativeMotion.gestureMove(actual, 500, 1800, 1200);
        NativeMotion.gestureMoveJava(expected, 500, 1800, 1200);
        assertArrayEquals(expected, actual, .0000001);
        assertEquals(Protocol.GESTURE_RECENTS, NativeMotion.gestureEnd(actual, 500, 1800, 1450, false));
        assertTrue("Missing native gesture symbol", NativeMotion.available());
    }
    @Test public void hookApkContainsWorkingNativeCloseWindowBackend() {
        assertTrue("Hook JNI library unavailable", NativeMotion.available());
        double[] lanes = {1800, -7500, 140, 1080, 100, 140, .28f, 0, 0};
        double[] actual = new double[9], expected = new double[9];
        for (int i = 0; i <= 120; i++) {
            NativeMotion.quadraticFrame(lanes, .26 * i / 120, .26, true, actual);
            NativeMotion.quadraticFrameJava(lanes, .26 * i / 120, .26, true, expected);
            assertArrayEquals(expected, actual, .0000001);
        }
        assertTrue("Missing close window symbol", NativeMotion.available());
    }
    @Test public void hookApkContainsWorkingNativeOverlapBackend() {
        assertTrue(NativeMotion.available());
        double[] brake = {500, 1000, 500 + 1000 * MotionOverlap.SECONDS / 3, .34, 1, .36};
        double[] next = {320, -5500, 140, .28, -.6, 0};
        for (int i = 0; i <= 80; i++) {
            double[] expected = next.clone(), actual = next.clone();
            double t = i / 1000.0;
            NativeMotion.overlapFrameJava(brake, t, MotionOverlap.SECONDS, expected);
            NativeMotion.overlapFrame(brake, t, MotionOverlap.SECONDS, actual);
            assertArrayEquals(expected, actual, .0000001);
        }
        assertTrue("Missing overlap JNI symbol", NativeMotion.available());
    }
}
