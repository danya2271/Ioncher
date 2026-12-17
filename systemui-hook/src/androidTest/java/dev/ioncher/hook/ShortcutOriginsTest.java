package dev.ioncher.hook;

import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.ShortcutIcon;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShortcutOriginsTest {
    private static final String PKG = "test.shortcuts";
    private static final String FIRST = ShortcutIcon.key("first"), SECOND = ShortcutIcon.key("second");
    private static final class Task extends ForegroundTasksTest.Task {
        final List<IBinder> launchCookies = new ArrayList<>();
        Task() {
            taskId = 42;
            baseActivity = topActivity = new ComponentName(PKG, PKG + ".Chat");
        }
    }

    @Test public void onlyTheMatchingLaunchCanReplaceTheReturnTarget() {
        var origins = new ShortcutOrigins();
        var task = new Task();
        var a = new Binder(); var b = new Binder();
        origins.record(PKG, FIRST, a, 10);
        origins.record(PKG, SECOND, b, 11);
        assertNull(origins.opening(task, 12)); // Same package isn't enough.
        task.launchCookies.add(a);
        assertEquals(FIRST, origins.opening(task, 13));
        assertNull(origins.opening(task, 14));
        assertEquals(FIRST, origins.returning(task, PKG));
        task.launchCookies.add(b);
        assertEquals(SECOND, origins.opening(task, 15));
        assertEquals(SECOND, origins.returning(task, PKG));
        origins.normalLaunch(task.taskId);
        assertEquals(PKG, origins.returning(task, PKG));
    }

    @Test public void mismatchedOrStaleCookiesCannotRedirectAnotherTask() {
        var origins = new ShortcutOrigins();
        var task = new Task();
        var cookie = new Binder();
        task.launchCookies.add(cookie);
        origins.record(PKG, FIRST, cookie, 10);
        task.userId = 10;
        assertNull(origins.opening(task, 11));
        task.userId = 0; task.displayId = 1;
        assertNull(origins.opening(task, 12));
        task.displayId = 0;
        assertNull(origins.opening(task, 1600));
        origins.record(PKG, FIRST, cookie, 1700);
        origins.cancel(1700);
        assertNull(origins.opening(task, 1800));
        origins.record(PKG, FIRST, cookie, 1900);
        assertEquals(FIRST, origins.opening(task, 2000));
        task.taskId++;
        assertEquals(PKG, origins.returning(task, PKG));
        task.taskId--;
        origins.retain(Set.of(SECOND));
        assertEquals(PKG, origins.returning(task, PKG));
    }
}
