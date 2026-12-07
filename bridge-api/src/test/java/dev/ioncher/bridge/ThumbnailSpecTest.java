package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class ThumbnailSpecTest {
    @Test public void keepsCardResolutionWithoutUpscalingOrExceedingMemoryBounds() {
        double scale = ThumbnailSpec.scale(1080, 2412, 821, 1640);
        assertTrue(1080 * scale >= 820);
        assertTrue(2412 * scale > 1600);
        assertEquals(1, ThumbnailSpec.scale(300, 600, 821, 1640), 0);
        for (int[] size : new int[][]{{1440, 3200}, {4096, 2048}, {4096, 4096}, {3200, 1440}}) {
            scale = ThumbnailSpec.scale(size[0], size[1], 1200, 2200);
            int w = Math.max(1, (int) (size[0] * scale)), h = Math.max(1, (int) (size[1] * scale));
            assertTrue(ThumbnailSpec.dimensions(w, h));
        }
        assertFalse(ThumbnailSpec.dimensions(2049, 100));
        assertFalse(ThumbnailSpec.dimensions(2048, 2048));
        assertFalse(ThumbnailSpec.dimensions(0, 100));
        assertThrows(IllegalArgumentException.class, () -> ThumbnailSpec.scale(0, 100, 10, 10));
    }
}
