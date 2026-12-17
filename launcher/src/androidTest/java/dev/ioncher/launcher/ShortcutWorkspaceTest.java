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
