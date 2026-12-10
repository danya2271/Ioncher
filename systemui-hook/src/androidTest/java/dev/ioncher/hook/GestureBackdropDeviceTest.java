package dev.ioncher.hook;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.NativeMotion;
import dev.ioncher.bridge.WindowTrajectory;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Numeric handoff only: no surface capability, private Shell object or transition claim. */
@RunWith(AndroidJUnit4.class)
public class GestureBackdropDeviceTest {
    private static final float[] SOURCE = {0, 0, 1080, 2400}, ICON = {80, 1900, 220, 2040};

    @Test public void windowToGestureTransfersTheExactSharedBackdrop() {
        assertTrue(NativeMotion.available());
        var window = new WindowTrajectory(SOURCE, ICON, true, null);
        window.step(window.durationMillis() / 2000.0);
        var handoff = new GestureHandoff();
        handoff.backdrop(window.depth(), window.wallpaperInset(), (float) window.snapshot()[11], window.wallpaperVelocity());
        var gesture = new RecentsMotionState(SOURCE, window.snapshot(), handoff.backdropDepth(), handoff.wallpaperInset());
        handoff.clear();
        gesture.drag(0, 0, 1_000_000_000L);
        assertEquals(.75f, gesture.backdrop(), 0);
        assertEquals(.3f, gesture.wallpaperInset(), .000001f);
        long duration = gesture.close(ICON, 0);
        gesture.closeFrame(0);
        assertEquals(.75f, gesture.backdrop(), 0);
        gesture.closeFrame(duration / 2000.0);
        assertEquals(.1875f, gesture.backdrop(), 0);
        assertEquals(.075f, gesture.wallpaperInset(), .000001f);
        gesture.closeFrame(duration / 1000.0);
        assertEquals(0f, gesture.backdrop(), 0);
        assertTrue(NativeMotion.available());
    }
    @Test public void clearedHandoffCannotRestoreOldBlurInAnotherGesture() {
        var handoff = new GestureHandoff();
        handoff.backdrop(.3f, .1f, 1f, 2f);
        handoff.clear();
        assertEquals(1f, handoff.backdropDepth(), 0);
        assertEquals(.34f, handoff.wallpaperInset(), 0);
    }
}
