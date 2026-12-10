package dev.ioncher.hook;

import dev.ioncher.bridge.BackdropMotion;
import org.junit.Test;
import static org.junit.Assert.*;

public class WallpaperZoomTest {
    @Test public void zoomKeepsTheViewportCenterFixedWithWallpaperParallax() {
        assertEquals(1f, WallpaperZoom.scale(0f), 0);
        assertEquals(1.2f, WallpaperZoom.scale(BackdropMotion.OPEN_INSET / 2), 0);
        assertEquals(1.4f, WallpaperZoom.scale(BackdropMotion.OPEN_INSET), 0);
        assertEquals(1.34f, WallpaperZoom.scale(BackdropMotion.CLOSE_INSET), 0);
        float center = 540, wallpaperLeft = -376;
        for (int i = 0; i <= 120; i++) {
            float inset = BackdropMotion.OPEN_INSET * i / 120f;
            float x = WallpaperZoom.position(wallpaperLeft, center, inset);
            assertEquals(center, x + (center - wallpaperLeft) * WallpaperZoom.scale(inset), .0002f);
        }
    }

    @Test public void platformFallbackUsesTheFullCurveWithoutHittingTheCapEarly() {
        for (float cap : new float[]{.05f, .1f, .4f, .6f})
        for (float peak : new float[]{BackdropMotion.OPEN_INSET, BackdropMotion.CLOSE_INSET}) {
            float previous = 1f;
            for (int i = 0; i <= 120; i++) {
                float depth = i / 120f;
                float zoomOut = WallpaperZoom.zoomOut(peak * depth, cap);
                assertTrue(zoomOut >= 0f && (i == 0 || zoomOut < previous));
                assertEquals(depth * peak / .4f * Math.min(cap, .4f), (1f - zoomOut) * cap, .000001f);
                previous = zoomOut;
            }
        }
    }
}
