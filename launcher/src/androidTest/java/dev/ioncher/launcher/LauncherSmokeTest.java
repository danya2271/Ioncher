package dev.ioncher.launcher;

import android.content.Intent;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.motion.NativeSpring;
import dev.ioncher.launcher.model.AppRepository;
import dev.ioncher.bridge.IIoncherBridge;
import dev.ioncher.launcher.ui.DrawerGestureLayout;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.view.View;
import android.view.ViewGroup;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LauncherSmokeTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);

    @Test public void homeAndNativeLibraryStart() {
        assertFalse(activity.getActivity().isFinishing());
        assertTrue(activity.getActivity().getWindow().getDecorView().isAttachedToWindow());
    }
    @Test public void appCatalogLoadsOnSupportedSdk() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var apps = new AppRepository(target).load();
        assertFalse("No launchable apps found in the test image", apps.isEmpty());
        for (var app : apps) {
            assertNotNull(app.getIcon());
            assertFalse(app.getLabel().isEmpty());
            assertNotNull(app.getUser());
        }
    }
    @Test public void librarySearchFiltersAndShowsEmptyState() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var catalog = new AppRepository(instrumentation.getTargetContext()).load();
        assertFalse("Test device has no launchable apps", catalog.isEmpty());
        String query = catalog.get(0).getLabel();
        var catalogReady = new java.util.concurrent.atomic.AtomicBoolean();
        // Wait for the real asynchronous catalog, not a fabricated fixture.
        long deadline = SystemClock.uptimeMillis() + 5000;
        var library = new AtomicReference<View>();
        do {
            instrumentation.runOnMainSync(() -> {
                var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
                var root = (DrawerGestureLayout) content.getChildAt(0);
                library.set(root.getChildAt(2));
                var matches = new java.util.ArrayList<View>();
                library.get().findViewsWithText(matches, query, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                if (!matches.isEmpty()) catalogReady.set(true);
            });
            if (catalogReady.get()) break;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        assertTrue("Async app catalog did not load", catalogReady.get());
        instrumentation.runOnMainSync(() -> {
            EditText input = findSearch(library.get());
            assertNotNull(input);
            input.setText(query);
            var matches = new java.util.ArrayList<View>();
            library.get().findViewsWithText(matches, query, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertFalse("Search removed a matching app", matches.isEmpty());
            input.setText("ioncher.no.such.app.9481");
            matches.clear();
            library.get().findViewsWithText(matches, "Ничего не найдено", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, matches.size());
            assertEquals(View.VISIBLE, matches.get(0).getVisibility());
            input.setText("");
            assertEquals(View.GONE, matches.get(0).getVisibility());
        });
    }
    private static EditText findSearch(View view) {
        if (view instanceof EditText input) return input;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText input = findSearch(group.getChildAt(i));
                if (input != null) return input;
            }
        }
        return null;
    }
    @Test public void nativeSpringCompletesOnChoreographer() throws Exception {
        var done = new CountDownLatch(1);
        var spring = new AtomicReference<NativeSpring>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var animation = new NativeSpring(value -> {
                if (value == 1f) done.countDown();
                return kotlin.Unit.INSTANCE;
            });
            spring.set(animation);
            animation.animateTo(1f);
        });
        assertTrue("Native spring did not finish", done.await(3, TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> spring.get().close());
    }
    @Test public void upwardDragOpensLibrary() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var root = new AtomicReference<DrawerGestureLayout>();
        instrumentation.runOnMainSync(() -> {
            var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            root.set((DrawerGestureLayout) content.getChildAt(0));
            var view = root.get();
            long time = SystemClock.uptimeMillis();
            // Sparse/coalesced input: the only MOVE may be consumed by interception.
            for (int i = 0; i <= 2; i++) {
                int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 2
                    ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                float y = view.getHeight() * (0.88f - 0.55f * i / 2f);
                var event = MotionEvent.obtain(time, time + i * 150, action,
                    view.getWidth() / 2f, y, 0);
                view.dispatchTouchEvent(event);
                event.recycle();
            }
        });
        SystemClock.sleep(700);
        instrumentation.runOnMainSync(() -> {
            assertEquals("Library did not open", 1f, root.get().getProgress(), .001f);
            assertEquals(android.view.View.VISIBLE, root.get().getChildAt(2).getVisibility());
        });
    }
    @Test public void nonSystemUiCannotUseBridge() throws Exception {
        Context caller = InstrumentationRegistry.getInstrumentation().getContext();
        var done = new CountDownLatch(1);
        var rejected = new java.util.concurrent.atomic.AtomicBoolean();
        var connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                try { IIoncherBridge.Stub.asInterface(binder).getProtocolVersion(); }
                catch (SecurityException expected) { rejected.set(true); }
                catch (android.os.RemoteException failed) { /* Does not satisfy identity rejection. */ }
                finally { done.countDown(); }
            }
            @Override public void onServiceDisconnected(ComponentName name) {}
        };
        var intent = new Intent().setComponent(new ComponentName(
            "dev.ioncher.launcher", "dev.ioncher.launcher.bridge.SystemUiBridgeService"));
        try {
            boolean bound = caller.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!bound) return;
            try {
                assertTrue("No Binder callback", done.await(5, TimeUnit.SECONDS));
                assertTrue("Bridge accepted app UID", rejected.get());
            } finally { caller.unbindService(connection); }
        } catch (SecurityException expected) {
            // Manifest STATUS_BAR_SERVICE prevents non-platform binding before Binder dispatch.
        }
    }
}
