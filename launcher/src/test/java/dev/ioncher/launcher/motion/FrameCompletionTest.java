package dev.ioncher.launcher.motion;

import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class FrameCompletionTest {
    @Test public void compositorCommitCompletesOnceWithoutWaitingForAnOccludedHome() {
        var completed = new ArrayList<Boolean>();
        var gate = new FrameCompletion(timeout -> { completed.add(timeout); return kotlin.Unit.INSTANCE; });
        assertTrue(completed.isEmpty());
        gate.surfaceCommitted();
        assertEquals(java.util.List.of(false), completed);
        gate.surfaceCommitted(); gate.timeout();
        assertEquals(1, completed.size());
    }
    @Test public void missingRendererTimesOutOnceAndLateCallbacksCannotFinishAgain() {
        var completed = new ArrayList<Boolean>();
        var gate = new FrameCompletion(timeout -> { completed.add(timeout); return kotlin.Unit.INSTANCE; });
        gate.timeout();
        gate.surfaceCommitted();
        gate.timeout();
        assertEquals(java.util.List.of(true), completed);
    }
    @Test public void cancellationMakesBothOldCallbacksHarmless() {
        var completed = new ArrayList<Boolean>();
        var gate = new FrameCompletion(timeout -> { completed.add(timeout); return kotlin.Unit.INSTANCE; });
        gate.cancel(); gate.surfaceCommitted(); gate.timeout();
        assertTrue(completed.isEmpty());
    }
}
