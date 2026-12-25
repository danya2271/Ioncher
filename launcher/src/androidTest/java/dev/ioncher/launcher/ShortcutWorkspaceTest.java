package dev.ioncher.launcher;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.launcher.model.ShortcutKey;
import dev.ioncher.launcher.model.WorkspacePlacement;
import dev.ioncher.launcher.model.WorkspaceStore;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShortcutWorkspaceTest {
    @Test public void confirmationIsResolvableAndProtected() {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var intent = new Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)
            .addCategory(Intent.CATEGORY_DEFAULT).setPackage(target.getPackageName());
        var result = target.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        assertNotNull(result);
        assertEquals(PinShortcutActivity.class.getName(), result.activityInfo.name);
        assertEquals("android.permission.ACCESS_SHORTCUTS", result.activityInfo.permission);
        assertTrue(result.activityInfo.exported);
    }
    @Test public void draggingFromFolderOnlyCommitsOnValidDropAndKeepsHiddenItems() {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var store = new WorkspaceStore(target); // Isolated in-memory edits; no save.
        String folder = "folder:drag-test";
        var visible = List.of(folder, "other", WorkspacePlacement.EMPTY, "last");
        store.setHome(new ArrayList<>(visible));
        store.getHome().add("hidden");
        store.getFolders().put(folder, new ArrayList<>(List.of("first", "second")));
        assertFalse(store.placeVisible(visible, "first", -1, folder));
        assertEquals(List.of("first", "second"), store.getFolders().get(folder));
        assertFalse(store.placeVisible(visible, "missing", 2, folder));
        assertTrue(store.placeVisible(visible, "first", 2, folder));
        assertFalse(store.getFolders().containsKey(folder));
        assertEquals(List.of("second", "other", "first", "last", "hidden"), store.getHome());
    }
    @Test public void missingSystemPinsUseFreeCellsWithoutMovingOtherTiles() {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var prefs = target.getSharedPreferences("orphan-pin-test", Context.MODE_PRIVATE);
        var context = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
        };
        prefs.edit().clear().apply();
        try {
            var store = new WorkspaceStore(context);
            var existing = new ShortcutKey(0, "test.app", "already-there");
            var missing = new ShortcutKey(0, "test.app", "chat:inbox");
            var other = new ShortcutKey(0, "test.app", "second-chat");
            var unavailable = new ShortcutKey(10, "test.app", "chat:inbox");
            store.setHome(new ArrayList<>(List.of("first", WorkspacePlacement.EMPTY,
                unavailable.getKey(), existing.getKey())));
            store.save();
            var systemPins = List.of(existing, missing, missing, other);
            store.restoreMissingPins(systemPins);
            var expected = List.of("first", missing.getKey(), unavailable.getKey(), existing.getKey(), other.getKey());
            assertEquals(expected, new WorkspaceStore(context).getHome());
            store.restoreMissingPins(systemPins);
            assertEquals(expected, store.getHome());
            store.removeShortcut(missing);
            store.restoreMissingPins(List.of(existing, other));
            assertEquals(List.of("first", WorkspacePlacement.EMPTY, unavailable.getKey(), existing.getKey(), other.getKey()),
                new WorkspaceStore(context).getHome());
        } finally { prefs.edit().clear().apply(); }
    }
    @Test public void pinUsesEmptySlotSurvivesReloadAndUninstallIsProfileScoped() {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var prefs = target.getSharedPreferences("shortcut-test-workspace", Context.MODE_PRIVATE);
        var context = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
        };
        prefs.edit().clear().apply();
        try {
            var store = new WorkspaceStore(context);
            String empty = WorkspacePlacement.EMPTY;
            store.setHome(new ArrayList<>(List.of("first", empty, "last")));
            store.save();
            var home = new ShortcutKey(0, "test.app", "chat:inbox");
            var work = new ShortcutKey(10, "test.app", "chat:inbox");
            var confirm = new WorkspaceStore(context);
            assertTrue(confirm.placeShortcut(home)); assertTrue(confirm.placeShortcut(home));
            assertTrue(confirm.placeShortcut(work));
            assertTrue(store.refreshHome()); assertFalse(store.refreshHome());
            assertEquals(List.of("first", home.getKey(), "last", work.getKey()), store.getHome());
            store.removePackageShortcuts("test.app", 0);
            assertEquals(List.of("first", empty, "last", work.getKey()), new WorkspaceStore(context).getHome());
            store.removeShortcut(work);
            assertEquals(List.of("first", empty, "last"), new WorkspaceStore(context).getHome());
        } finally { prefs.edit().clear().apply(); }
    }
}
