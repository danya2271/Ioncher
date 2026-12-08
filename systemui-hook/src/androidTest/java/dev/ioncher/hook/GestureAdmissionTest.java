package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Capability-free admission tests; no HOME role change or injected Shell required. */
@RunWith(AndroidJUnit4.class)
public class GestureAdmissionTest {
    private static final class Fixture {
        final Handler main = new Handler(Looper.getMainLooper());
        final AtomicInteger reads = new AtomicInteger(), homeAdmissions = new AtomicInteger();
        final InteractiveRecents recents;
        Fixture(ActivityManager.RunningTaskInfo foreground) throws Exception {
            var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            var client = new BridgeClient(context, main, main, "admission fixture, no client");
            recents = new InteractiveRecents(context, main, client, new RecentsAccess(), () -> {
                reads.incrementAndGet();
                return foreground;
            }, task -> {
                homeAdmissions.incrementAndGet();
                return 0;
            });
        }
        InteractiveRecents.GestureStart begin() {
            return recents.beginProviderGesture(100, 100, SystemClock.uptimeMillis(), new Binder());
        }
    }
    private static ActivityManager.RunningTaskInfo task(String app) {
        var task = new ActivityManager.RunningTaskInfo();
        task.topActivity = new ComponentName(app, app + ".Main");
        return task;
    }
    @Test public void homeSnapshotRoutesToHistoryWithoutAnotherForegroundQuery() throws Exception {
        var f = new Fixture(task("dev.ioncher.launcher"));
        assertEquals(new InteractiveRecents.GestureStart(0, 0), f.begin());
        assertEquals(1, f.reads.get());
        assertEquals(1, f.homeAdmissions.get());
    }
    @Test public void appOrMissingTaskNeverRoutesToHomeHistory() throws Exception {
        for (var foreground : new ActivityManager.RunningTaskInfo[]{task("test.chat"), null}) {
            var f = new Fixture(foreground);
            assertEquals(new InteractiveRecents.GestureStart(0, 0), f.begin());
            assertEquals(1, f.reads.get());
            assertEquals(0, f.homeAdmissions.get());
        }
    }
    @Test public void existingSessionDoesNotQueryForegroundOrStartAHomeSession() throws Exception {
        var f = new Fixture(task("dev.ioncher.launcher"));
        var type = Class.forName(InteractiveRecents.class.getName() + "$Session");
        var constructor = type.getDeclaredConstructor(InteractiveRecents.class, long.class);
        constructor.setAccessible(true);
        var session = constructor.newInstance(f.recents, 42L);
        var active = PrivateAccess.field(InteractiveRecents.class, "active");
        active.set(f.recents, session);
        assertEquals(new InteractiveRecents.GestureStart(0, 0), f.begin());
        assertSame(session, active.get(f.recents));
        assertEquals(0, f.reads.get());
        assertEquals(0, f.homeAdmissions.get());
    }
    @Test public void invalidOrMissingInputLifetimeNeverReadsTasks() throws Exception {
        var f = new Fixture(task("dev.ioncher.launcher"));
        long now = SystemClock.uptimeMillis();
        assertThrows(IllegalArgumentException.class, () ->
            f.recents.beginProviderGesture(Float.NaN, 100, now, new Binder()));
        assertEquals(new InteractiveRecents.GestureStart(0, 0),
            f.recents.beginProviderGesture(100, 100, now, null));
        assertEquals(0, f.reads.get());
        assertEquals(0, f.homeAdmissions.get());
    }
}
