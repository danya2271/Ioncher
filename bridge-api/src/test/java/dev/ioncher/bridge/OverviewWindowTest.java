package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class OverviewWindowTest {
    private final float[] full = {0, 0, 1080, 1920};
    @Test public void centerAndPartlyOffscreenCardsExpandOpaqueWithTheirOwnCorners() {
        for (float[] card : new float[][]{{172,268,906,1573}, {-132,306,562,1539}}) {
            var window = WindowTrajectory.fromOverview(full, card, 73f, AnimationSettings.DEFAULT);
            double[] first = window.snapshot();
            for (int i = 0; i < 4; i++) assertEquals(card[i], first[i*2], 0);
            assertEquals(1, window.alpha(), 0); assertEquals(73, window.radius(), 0);
            double width = card[2] - card[0], radius = 73;
            for (int i = 1; i <= 100; i++) {
                window.advanceTo(window.durationMillis() * i / 100000.0);
                double next = window.value(2) - window.value(0);
                assertTrue(next >= width); assertTrue(next <= 1080);
                assertTrue(window.radius() <= radius); assertTrue(window.radius() >= 0);
                assertEquals(1, window.alpha(), 0); assertEquals(0, window.depth(), 0);
                assertEquals(0, window.wallpaperInset(), 0);
                width = next; radius = window.radius();
            }
            for (int i = 0; i < 4; i++) assertEquals(full[i], window.snapshot()[i*2], 0);
            assertEquals(0, window.radius(), 0); assertTrue(window.settled());
        }
    }
    @Test public void speedIsCapturedAndInvalidGeometryDoesNotCreateMotion() {
        float[] card = {172, 268, 906, 1573};
        var window = WindowTrajectory.fromOverview(full, card, 73, new AnimationSettings(0,0,0,100));
        assertEquals(380, window.durationMillis());
        for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1, 4097})
            assertThrows(IllegalArgumentException.class, () -> WindowTrajectory.fromOverview(full,card,invalid,AnimationSettings.DEFAULT));
        assertThrows(IllegalArgumentException.class, () -> WindowTrajectory.fromOverview(full,new float[]{0,0,0,5},0,AnimationSettings.DEFAULT));
    }
}
