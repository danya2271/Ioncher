package dev.ioncher.hook;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QuickSwitchOrderTest {
    @Test public void reverseSwitchPreservesOrderAfterSystemMruChanges() {
        var order = new QuickSwitchOrder();
        assertEquals(20, order.select(List.of(10, 20, 30), 10, 1, 100));
        order.launched(20, 110);
        assertEquals(10, order.select(List.of(20, 10, 30), 20, -1, 200));
        assertEquals(30, order.select(List.of(20, 10, 30), 20, 1, 210));
    }

    @Test public void removedTasksAreSkippedAndEndsDoNotWrap() {
        var order = new QuickSwitchOrder();
        assertEquals(20, order.select(List.of(10, 20, 30, 40), 10, 1, 100));
        order.launched(20, 110);
        assertEquals(40, order.select(List.of(20, 10, 40), 20, 1, 200));
        order.launched(40, 210);
        assertEquals(-1, order.select(List.of(40, 20, 10), 40, 1, 220));
        assertEquals(-1, new QuickSwitchOrder().select(List.of(10), 10, -1, 100));
        assertEquals(-1, new QuickSwitchOrder().select(List.of(), 10, 1, 100));
    }

    @Test public void staleHistoryForegroundChangesAndClearUseFreshOrder() {
        var order = new QuickSwitchOrder();
        order.select(List.of(10, 20, 30), 10, 1, 100);
        order.launched(20, 110);
        assertEquals(-1, order.select(List.of(20, 10, 30), 20, -1, 5111));
        assertEquals(10, order.select(List.of(30, 10, 20), 30, 1, 5200));
        order.clear();
        assertEquals(20, order.select(List.of(30, 20, 10), 30, 1, 5210));
    }

    @Test public void malformedCatalogueAndDirectionAreRejected() {
        var order = new QuickSwitchOrder();
        assertThrows(IllegalArgumentException.class, () -> order.select(List.of(1, 1), 1, 1, 100));
        assertThrows(IllegalArgumentException.class, () -> order.select(List.of(-1), -1, 1, 100));
        assertThrows(IllegalArgumentException.class, () -> order.select(List.of(1), 1, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> order.select(List.of(1), 1, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> order.select(
            java.util.stream.IntStream.range(0, 33).boxed().toList(), 0, 1, 100));
    }
}
