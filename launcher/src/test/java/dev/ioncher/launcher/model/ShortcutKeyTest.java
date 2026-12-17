package dev.ioncher.launcher.model;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShortcutKeyTest {
    @Test public void identityIncludesSerialPackageAndOpaqueId() {
        var key = new ShortcutKey(0, "com.startless.client", "proxgram.chats");
        assertEquals("shortcut:0:com.startless.client:proxgram.chats", key.getKey());
        assertEquals(key, ShortcutKey.Companion.parse(key.getKey()));
        var work = new ShortcutKey(12, "test.app", "conversation:42:тест");
        assertEquals(work, ShortcutKey.Companion.parse(work.getKey()));
        assertNotEquals(work, new ShortcutKey(0, "test.app", work.getId()));
    }
    @Test public void unrelatedAndInvalidEntriesAreNotShortcuts() {
        for (String invalid : new String[]{"0:test.app/Main", "folder:42", "empty:", "shortcut:0:pkg",
                "shortcut:0::id", "shortcut:-1:pkg:id", "shortcut:0:pkg:", "shortcut:0:pkg:" + "x".repeat(1025)})
            assertNull(ShortcutKey.Companion.parse(invalid));
    }
}
