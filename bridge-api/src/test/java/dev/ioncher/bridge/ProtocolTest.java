package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProtocolTest {
    @Test public void refusesOwnershipInObservationRevision() {
        assertTrue(Protocol.compatible(1, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(2, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(1, 0));
        assertFalse(Protocol.compatible(1, Protocol.CAP_OBSERVE | Protocol.CAP_OWN_TRANSITION));
    }
    @Test public void rejectsUnboundedBinderInputs() {
        assertThrows(IllegalArgumentException.class, () -> Protocol.validateNotice(0, 1));
        assertThrows(IllegalArgumentException.class, () -> Protocol.validateNotice(1, 513));
        assertThrows(IllegalArgumentException.class, () -> Protocol.bounded("abcd", 3));
        assertThrows(IllegalArgumentException.class, () -> Protocol.bounded(null, 3));
        Protocol.validateNotice(1, 0);
        assertEquals("adapter", Protocol.bounded("adapter", 64));
    }
}
