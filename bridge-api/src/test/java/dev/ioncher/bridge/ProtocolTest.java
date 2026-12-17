package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProtocolTest {
    @Test public void refusesOwnershipInObservationRevision() {
        assertTrue(Protocol.compatible(Protocol.VERSION, Protocol.CAP_OBSERVE));
        assertTrue(Protocol.compatible(Protocol.VERSION, Protocol.CAP_OBSERVE | Protocol.CAP_INTERACTIVE_RECENTS));
        assertFalse(Protocol.compatible(23, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(22, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(1, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(5, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(6, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(7, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(8, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(10, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(18, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(17, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(16, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(15, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(14, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(11, Protocol.CAP_OBSERVE));
        assertFalse(Protocol.compatible(Protocol.VERSION, 0));
        assertFalse(Protocol.compatible(Protocol.VERSION, Protocol.CAP_OBSERVE | Protocol.CAP_OWN_TRANSITION));
    }
    @Test public void shortcutTargetsAreBoundedAndIsolatedFromTheMainPackage() {
        var a = ShortcutIcon.key("shortcut:0:test.pkg:chat:private");
        assertTrue(ShortcutIcon.valid(a));
        assertFalse(a.contains("private"));
        assertNotEquals(a, ShortcutIcon.key("shortcut:0:test.pkg:chat"));
        assertNotEquals(a, ShortcutIcon.key("shortcut:10:test.pkg:chat:private"));
        assertFalse(ShortcutIcon.valid("test.pkg/.Main"));
        assertFalse(ShortcutIcon.valid(a + "0"));
        assertFalse(ShortcutIcon.valid(a.substring(0, a.length() - 1) + "/"));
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
