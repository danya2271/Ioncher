package dev.ioncher.hook;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.NativeMotion;
import dev.ioncher.bridge.Protocol;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Numeric handoff only: no surface capability, private Shell object or transition claim. */
@RunWith(AndroidJUnit4.class)
public class GestureBackdropDeviceTest {
    @Test public void windowToGestureTransfersAnIndependentNativeEnvelope() {
        assertTrue(NativeMotion.available());
        var window = new GestureBackdrop();
        window.window(false, 1, 1080, 140);
        float before = window.window(false, .05f, 280, 140);
        var handoff = new GestureHandoff(); handoff.backdrop(window);
        window.clear();
        var gesture = new GestureBackdrop(); handoff.inheritBackdrop(gesture);
        handoff.clear();
        assertEquals(before, gesture.frame(Protocol.GESTURE_DRAG, .05f, 280, 140), 0);
        assertEquals(before, gesture.frame(Protocol.GESTURE_HOME, .05f, 280, 140), 0);
        assertEquals(0, gesture.frame(Protocol.GESTURE_HOME, 0, 140, 140), 0);
        assertTrue(NativeMotion.available());
    }
    @Test public void clearedHandoffCannotRestoreOldBlurInAnotherGesture() {
        var old = new GestureBackdrop(); old.window(false, 1, 1080, 140);
        var handoff = new GestureHandoff(); handoff.backdrop(old); handoff.clear();
        var next = new GestureBackdrop(); handoff.inheritBackdrop(next);
        assertFalse(next.initialized());
        assertEquals(0, next.frame(Protocol.GESTURE_DRAG, 0, 1080, 140), 0);
        assertEquals(1, next.frame(Protocol.GESTURE_DRAG, .15f, 950, 140), 0);
    }
}
