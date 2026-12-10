package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class AnimationSettingsTest {
    @Test public void defaultsUseTheRequestedProfileAndEnforceBounds() {
        var defaults = AnimationSettings.DEFAULT;
        assertEquals(475, defaults.duration(380));
        assertEquals(325, defaults.duration(260));
        assertEquals(.40f, defaults.openingInset(), 0);
        assertEquals(.34f, defaults.closingInset(), 0);
        assertEquals(.95f, defaults.blurOpacity(), 0);
        assertEquals(80, defaults.speed());
        assertEquals(100, new AnimationSettings(0, 0, 0, AnimationSettings.MAX_SPEED).duration(140));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSettings(-1, 28, 100, 100));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSettings(40, 41, 100, 100));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSettings(40, 28, 101, 100));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSettings(40, 28, 100, 79));
        assertThrows(IllegalArgumentException.class, () -> new AnimationSettings(40, 28, 100, 141));
    }

    @Test public void customSpeedRescalesBothClocksWithoutChangingTheShape() {
        var profile = new AnimationSettings(16, 9, 65, 125);
        float[] full = {0, 0, 1080, 2400}, icon = {80, 1900, 220, 2040};
        for (boolean opening : new boolean[]{true, false}) {
            var normal = new WindowTrajectory(full, icon, opening, null);
            var custom = new WindowTrajectory(full, icon, opening, null,
                opening ? 0 : profile.closingInset(), 0, false, profile);
            long duration = custom.durationMillis();
            assertEquals(opening ? 304 : 208, duration);
            for (double time : new double[]{0, .1, .25, .5, .8, 1}) {
                custom.advanceTo(time * duration / 1000);
                normal.advanceTo(time * normal.durationMillis() / 1000);
                for (int i=0; i<4; i++) assertEquals(normal.value(i), custom.value(i), 1e-8);
                float expectedInset = (opening ? profile.openingInset() : profile.closingInset()) * normal.depth();
                assertEquals(expectedInset, custom.wallpaperInset(), 1e-6f);
            }
            assertTrue(custom.settled());
        }
    }
}
