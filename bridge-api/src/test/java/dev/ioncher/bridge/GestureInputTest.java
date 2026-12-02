package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class GestureInputTest {
    @Test public void orderedMoveAndOneRelease() {
        GestureInput order = new GestureInput(100);
        assertTrue(order.accept(2, 100));
        assertTrue(order.accept(2, 110));
        assertTrue(order.accept(1, 120));
        assertFalse(order.accept(1, 120));
        assertFalse(order.accept(2, 130));
    }
    @Test public void rejectsReorderedAndUnknownActions() {
        GestureInput order = new GestureInput(100);
        assertFalse(order.accept(2, 99));
        assertFalse(order.accept(0, 110));
        assertFalse(order.accept(5, 110));
        assertTrue(order.accept(3, 110));
        assertFalse(order.accept(2, 120));
    }
    @Test public void boundedCoordinatesAndMonotonicClock() {
        GestureInput.validate(1080, 2412, 100, 100);
        for (float bad : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -16385, 16385}) {
            assertThrows(IllegalArgumentException.class, () -> GestureInput.validate(bad, 0, 100, 100));
            assertThrows(IllegalArgumentException.class, () -> GestureInput.validate(0, bad, 100, 100));
        }
        assertThrows(IllegalArgumentException.class, () -> GestureInput.validate(0, 0, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> GestureInput.validate(0, 0, 121, 100));
        assertThrows(IllegalArgumentException.class, () -> GestureInput.validate(0, 0, 1, 1002));
    }
    @Test public void cancelOnlyOnce() {
        GestureInput order = new GestureInput(1);
        assertTrue(order.accept(3, 1));
        assertFalse(order.accept(1, 2));
    }
}
