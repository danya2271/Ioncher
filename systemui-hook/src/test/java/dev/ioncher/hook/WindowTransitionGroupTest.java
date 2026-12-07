package dev.ioncher.hook;

import dev.ioncher.bridge.TransitionLease.Reason;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class WindowTransitionGroupTest {
    @Test public void rootWaitsForEveryConcurrentChildAndCleanupRunsOnceInReverseOrder() {
        var released = new ArrayList<Integer>();
        var group = new WindowTransitionGroup<Integer>((id, reason) -> released.add(id),
            (id, reason) -> fail("Unexpected cancellation"));
        assertTrue(group.add(1)); assertTrue(group.add(2));
        group.finish(1, Reason.FINISHED);
        assertTrue(released.isEmpty());
        // A root waiting for its children may still accept the next rapid task launch.
        assertTrue(group.add(3));
        group.finish(3, Reason.FINISHED);
        assertTrue(released.isEmpty());
        group.finish(2, Reason.FINISHED);
        assertEquals(List.of(3, 2, 1), released);
        group.finish(1, Reason.CANCELLED);
        assertEquals(3, released.size());
        assertFalse(group.add(4));
    }
    @Test public void timeoutAndSynchronousCancellationCannotReleaseTwice() {
        var owner = new AtomicReference<WindowTransitionGroup<Integer>>();
        var released = new ArrayList<Integer>();
        var cancelled = new ArrayList<Integer>();
        var group = new WindowTransitionGroup<Integer>((id, reason) -> {
            assertEquals(Reason.TIMEOUT, reason); released.add(id);
            owner.get().finish(id, reason);
        }, (id, reason) -> {
            cancelled.add(id); owner.get().finish(id, reason);
        });
        owner.set(group);
        group.add(1); group.add(2); group.add(3);
        group.finish(1, Reason.TIMEOUT);
        assertEquals(List.of(2, 3), cancelled);
        assertEquals(List.of(3, 2, 1), released);
        assertTrue(group.closed());
    }
    @Test public void groupIsBoundedAndUnknownOrDuplicateCompletionDoesNotCount() {
        var released = new ArrayList<Integer>();
        var group = new WindowTransitionGroup<Integer>((id, reason) -> released.add(id), (id, reason) -> {});
        for (int i = 0; i < 8; i++) assertTrue(group.add(i));
        assertFalse(group.add(8)); assertFalse(group.add(0));
        group.finish(999, Reason.FINISHED);
        for (int i = 0; i < 7; i++) { group.finish(i, Reason.FINISHED); group.finish(i, Reason.FINISHED); }
        assertTrue(released.isEmpty());
        group.finish(7, Reason.FINISHED);
        assertEquals(8, released.size());
    }
    @Test public void unknownMergeAbortsChildrenEvenAfterRootHasVisuallyFinished() {
        var reference = new AtomicReference<WindowTransitionGroup<Integer>>();
        var released = new ArrayList<Integer>();
        var group = new WindowTransitionGroup<Integer>((id, reason) -> released.add(id),
            (id, reason) -> reference.get().finish(id, reason));
        reference.set(group);
        group.add(1); group.add(2);
        group.finish(1, Reason.FINISHED);
        group.abort(Reason.CANCELLED);
        assertEquals(List.of(2, 1), released);
        assertTrue(group.closed());
    }
    @Test public void completedChildrenCanRetireDuringHundredsOfReversalsWithoutLosingRoot() {
        var released = new ArrayList<Integer>();
        var group = new WindowTransitionGroup<Integer>((id, reason) -> released.add(id),
            (id, reason) -> fail("Unexpected cancellation"));
        assertTrue(group.add(0)); assertTrue(group.add(1));
        group.finish(0, Reason.FINISHED);
        assertFalse(group.retire(0));
        for (int id = 2; id <= 200; id++) {
            assertTrue(group.add(id));
            group.finish(id - 1, Reason.FINISHED);
            assertTrue(group.retire(id - 1));
            assertFalse(group.retire(id));
            assertEquals(2, group.members().size());
        }
        assertFalse(group.closed());
        group.finish(200, Reason.FINISHED);
        assertEquals(201, released.size());
        assertEquals(Integer.valueOf(0), released.get(200));
        assertTrue(group.closed());
    }
}
