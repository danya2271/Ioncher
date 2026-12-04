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
}
