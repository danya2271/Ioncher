package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.ioncher.bridge.GestureDirection.Owner.*;

public class GestureDirectionTest {
    @Test public void tapAndJitterDoNotTakeOwnership() {
        var direction = new GestureDirection(500, 2000, 400);
        assertEquals(PENDING, direction.move(505, 1995));
        assertEquals(PENDING, direction.move(500, 2000));
    }
    @Test public void horizontalBothDirectionsStayWithStockEvenAfterTurningUp() {
        for (int sign : new int[]{-1, 1}) {
            var direction = new GestureDirection(500, 2000, 400);
            assertEquals(STOCK, direction.move(500 + sign * 25, 1998));
            assertEquals(STOCK, direction.move(500, 1400));
        }
    }
    @Test public void diagonalAndDownwardStayWithStock() {
        assertEquals(STOCK, new GestureDirection(500, 2000, 400).move(520, 1980));
        assertEquals(STOCK, new GestureDirection(500, 2000, 400).move(500, 2021));
    }
    @Test public void verticalLocksOnlyAfterStockSlop() {
        var direction = new GestureDirection(500, 2000, 400);
        assertEquals(PENDING, direction.move(500, 1981));
        assertEquals(VERTICAL, direction.move(503, 1979));
        assertEquals(VERTICAL, direction.move(900, 1950));
    }
    @Test public void sparseMoveCanChooseDirectionAndInvalidInputFailsToStock() {
        assertEquals(VERTICAL, new GestureDirection(500, 2000, 400).move(510, 1500));
        assertEquals(STOCK, new GestureDirection(500, 2000, 400).move(Float.NaN, 1500));
        assertThrows(IllegalArgumentException.class, () -> new GestureDirection(0, 0, Float.NaN));
    }
}
