package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static dev.ioncher.bridge.QuickstepHandoff.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QuickstepHandoffDeviceTest {
    @Test public void nativePolicyEnforcesDrainDisposeRestoreAcrossJni() {
        try (QuickstepHandoff gate = new QuickstepHandoff()) {
            assertEquals(STOP_STOCK, gate.advance(REQUEST, 0, 100, ALL_PROOFS));
            long id = gate.generation();
            assertEquals(NONE, gate.advance(CLIENT_READY, id, 101, 0));
            assertEquals(STOPPING, gate.phase());
            assertEquals(START_CLIENT, gate.advance(STOCK_RELEASED, id, 102, 0));
            gate.advance(CLIENT_READY, id, 103, 0);
            assertEquals(ACTIVE, gate.phase());
            assertEquals(DRAIN_CLIENT, gate.advance(ROLLBACK, id, 104, 0));
            assertEquals(NONE, gate.advance(CLIENT_RELEASED, id, 105, 0));
            assertEquals(DISPOSE_CLIENT, gate.advance(SESSION_DRAINED, id, 106, 0));
            assertEquals(RESTORE_STOCK, gate.advance(CLIENT_RELEASED, id, 107, 0));
            gate.advance(STOCK_READY, id, 108, 0);
            assertEquals(STOCK, gate.phase());
        }
    }
    @Test public void refusalMissingProofsTimeoutAndClosedHandleCannotAcquire() {
        try (QuickstepHandoff gate = new QuickstepHandoff()) {
            assertEquals(NONE, gate.advance(REQUEST, 0, 100, ALL_PROOFS & ~16));
            assertEquals(STOCK, gate.phase());
            gate.advance(REQUEST, 0, 101, ALL_PROOFS);
            gate.advance(STOCK_RETAINED, gate.generation(), 102, 0);
            assertEquals(STOCK, gate.phase());
            gate.advance(REQUEST, 0, 103, ALL_PROOFS);
            assertEquals(BLOCK_RECOVERY, gate.advance(TICK, gate.generation(), 1603, 0));
            assertEquals(BLOCKED, gate.phase());
        }
        QuickstepHandoff closed = new QuickstepHandoff(); closed.close(); closed.close();
        assertThrows(IllegalStateException.class, () -> closed.advance(REQUEST, 0, 100, ALL_PROOFS));
        try (QuickstepHandoff gate = new QuickstepHandoff()) {
            assertThrows(IllegalStateException.class, () -> gate.advance(9, 0, 100, 0));
            assertThrows(IllegalStateException.class, () -> gate.advance(REQUEST, 0, 100, 64));
        }
    }
}
