package dev.ioncher.launcher.model;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class WorkspacePlacementTest {
    @Test public void emptyCellsAndPageBoundaryArePreserved() {
        var placed = WorkspacePlacement.INSTANCE.place(List.of("app:a"), "app:b", 23);
        assertEquals(24, placed.size());
        assertEquals("app:a", placed.get(0));
        assertEquals(WorkspacePlacement.EMPTY, placed.get(22));
        assertEquals("app:b", placed.get(23));
    }
    @Test public void movingAnExistingIconDoesNotDuplicateOrCompactItsOldNeighbours() {
        var placed = WorkspacePlacement.INSTANCE.place(List.of("app:a", "app:b", "app:c"), "app:a", 5);
        assertEquals(WorkspacePlacement.EMPTY, placed.get(0));
        assertEquals("app:b", placed.get(1));
        assertEquals("app:c", placed.get(2));
        assertEquals("app:a", placed.get(5));
        assertEquals(1L, placed.stream().filter("app:a"::equals).count());
    }
    @Test public void movingSwapsOnlySourceAndDestinationAndRetainsSparseCells() {
        String empty = WorkspacePlacement.EMPTY, shortcut = "shortcut:0:test.app:chats";
        var before = List.of("a", empty, "folder:1", "b", shortcut);
        assertEquals(List.of("a", empty, shortcut, "b", "folder:1"),
            WorkspacePlacement.INSTANCE.place(before,shortcut,2));
        assertEquals(before,WorkspacePlacement.INSTANCE.place(before,shortcut,4));
        assertEquals(List.of("a", shortcut, "folder:1", "b"),WorkspacePlacement.INSTANCE.place(before,shortcut,1));
    }
    @Test public void occupiedSlotInsertsAndInputRemainsUntouched() {
        var original = List.of("app:a", "app:b");
        var placed = WorkspacePlacement.INSTANCE.place(original, "app:c", 1);
        assertEquals(List.of("app:a", "app:c", "app:b"), placed);
        assertEquals(List.of("app:a", "app:b"), original);
        assertThrows(IllegalArgumentException.class, () ->
            WorkspacePlacement.INSTANCE.place(original, "app:c", 4096));
    }
}
