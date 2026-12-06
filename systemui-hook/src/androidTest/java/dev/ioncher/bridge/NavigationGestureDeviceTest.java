package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NavigationGestureDeviceTest {
    @Test public void nativeDirectionLocksAndBothSwitchDirectionsCrossJni() {
        assertTrue("JNI library unavailable", NativeMotion.available());
        var gesture = new NavigationGesture();
        gesture.begin(500, 1910, 100, 1080, 20);
        assertEquals(NavigationGesture.PENDING, gesture.move(505, 1906, 110));
        assertEquals(NavigationGesture.VERTICAL, gesture.move(500, 1850, 130));
        assertEquals(NavigationGesture.VERTICAL, gesture.move(800, 1850, 160));
        assertEquals(0, gesture.end(850, 1850, 170, false));
        for (int sign : new int[]{-1, 1}) {
            gesture.begin(500, 1910, 100, 1080, 20);
            assertEquals(NavigationGesture.HORIZONTAL, gesture.move(500 + sign * 50, 1908, 130));
            gesture.move(500 + sign * 250, 1900, 300);
            assertEquals(sign, gesture.end(500 + sign * 250, 1900, 500, false));
            assertEquals(0, gesture.end(500 + sign * 250, 1900, 501, false));
        }
    }

    @Test public void pauseReverseCancelAndStaleReleaseDoNotSwitch() {
        var gesture = new NavigationGesture();
        gesture.begin(500, 1910, 100, 1080, 20);
        gesture.move(550, 1910, 125);
        assertEquals(1, gesture.end(560, 1910, 135, false));
        gesture.begin(500, 1910, 100, 1080, 20);
        gesture.move(550, 1910, 125);
        assertEquals(0, gesture.end(550, 1910, 400, false));
        gesture.begin(500, 1910, 100, 1080, 20);
        gesture.move(700, 1910, 250);
        gesture.move(660, 1910, 270);
        assertEquals(0, gesture.end(600, 1910, 290, false));
        for (boolean cancel : new boolean[]{false, true}) {
            gesture.begin(500, 1910, 100, 1080, 20);
            gesture.move(800, 1910, 200);
            assertEquals(0, gesture.end(800, 1910, cancel ? 210 : 150, cancel));
        }
    }

    @Test public void invalidGeometryFailsWithoutBreakingNextGesture() {
        var gesture = new NavigationGesture();
        assertThrows(IllegalArgumentException.class, () -> gesture.begin(0, 0, 100, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> gesture.begin(Float.NaN, 0, 100, 1080, 20));
        assertThrows(IllegalArgumentException.class, () -> gesture.begin(0, 0, 0, 1080, 20));
        assertThrows(IllegalArgumentException.class, () -> gesture.begin(0, 0, 100, 1080, 2000));
        gesture.begin(500, 1910, 100, 1080, 20);
        assertEquals(NavigationGesture.REJECTED, gesture.move(540, 1870, 120));
        assertEquals(0, gesture.end(540, 1870, 130, false));
    }
}
