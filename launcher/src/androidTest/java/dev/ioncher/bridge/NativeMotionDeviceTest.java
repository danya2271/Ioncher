package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Explicit JNI coverage: a silently selected Java fallback must fail these tests. */
@RunWith(AndroidJUnit4.class)
public class NativeMotionDeviceTest {
    private static final float[] SOURCE_ICON = {0, 80, 1080, 1820, 50, 1850, 150, 1950};

    @Test public void nativeWindowFramesMatchJavaReferenceAtEverySample() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        float[] actual = new float[7], expected = new float[7];
        float[] nativePose = new float[7], javaPose = new float[7];
        for (boolean opening : new boolean[]{false, true}) {
            for (int i = 0; i <= 120; i++) {
                double time = i / 120.0;
                NativeMotion.window(SOURCE_ICON, opening, time, actual);
                NativeMotion.windowJava(SOURCE_ICON, opening, time, expected);
                assertArrayEquals("Window sample " + i, expected, actual, .002f);
                NativeMotion.pose(1080, 1740, actual[0], actual[1], actual[2], actual[3], nativePose);
                NativeMotion.poseJava(1080, 1740, actual[0], actual[1], actual[2], actual[3], javaPose);
                assertArrayEquals("Cover sample " + i, javaPose, nativePose, .003f);
            }
        }
        assertTrue("A missing JNI symbol selected fallback", NativeMotion.available());
    }

    @Test public void nativeFingerTrackingAndSettlementMatchJavaReference() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        float[] actual = new float[4], expected = new float[4];
        for (boolean finger : new boolean[]{false, true}) {
            for (float horizontal : new float[]{-2, -.25f, 0, .25f, 2}) {
                for (int i = 0; i <= 120; i++) {
                    float time = i / 120f;
                    NativeMotion.rect(SOURCE_ICON, time, finger, horizontal, actual);
                    NativeMotion.rectJava(SOURCE_ICON, time, finger, horizontal, expected);
                    assertArrayEquals("Rect sample " + i, expected, actual, .002f);
                    for (float speed : new float[]{-1, 0, 1, 3, 4}) {
                        assertEquals(NativeMotion.settleJava(time, speed),
                            NativeMotion.settle(time, speed), .00001f);
                    }
                }
            }
        }
        assertTrue("A missing JNI symbol selected fallback", NativeMotion.available());
    }

    @Test public void malformedInputsDoNotDisableNativeBackend() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        assertThrows(IllegalArgumentException.class,
            () -> NativeMotion.window(SOURCE_ICON, true, Double.NaN, new float[7]));
        assertThrows(IllegalArgumentException.class,
            () -> NativeMotion.pose(0, 100, 0, 0, 100, 100, new float[7]));
        assertThrows(IllegalArgumentException.class,
            () -> NativeMotion.rect(SOURCE_ICON, Float.POSITIVE_INFINITY, true, 0, new float[4]));
        assertThrows(IllegalArgumentException.class,
            () -> NativeMotion.settle(.5f, Float.NaN));
        float[] frame = new float[7];
        NativeMotion.window(SOURCE_ICON, false, 1, frame);
        assertArrayEquals(new float[]{50, 1850, 150, 1950},
            new float[]{frame[0], frame[1], frame[2], frame[3]}, 0);
        assertTrue("Validation failure disabled JNI", NativeMotion.available());
    }
}
