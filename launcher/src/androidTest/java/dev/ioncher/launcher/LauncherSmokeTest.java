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
import dev.ioncher.bridge.IQuickstepRelay;
import dev.ioncher.launcher.ui.DrawerGestureLayout;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import dev.ioncher.launcher.ui.AppIconView;
import dev.ioncher.launcher.ui.WorkspacePager;
import dev.ioncher.launcher.ui.WorkspaceGrid;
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
    @Test public void systemWallpaperIsNotCoveredByLauncher() {
        assertTrue((activity.getActivity().getWindow().getAttributes().flags &
            WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0);
        var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
        var root = (DrawerGestureLayout) content.getChildAt(0);
        assertFalse(root.getChildAt(0) instanceof android.opengl.GLSurfaceView);
        assertNull(root.getChildAt(0).getBackground());
    }
    @Test public void workspaceUsesWholeViewportWithoutHeaderOrVerticalScroll() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var laidOut = new java.util.concurrent.atomic.AtomicBoolean();
        var layoutState = new AtomicReference<String>("not measured");
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            instrumentation.runOnMainSync(() -> {
                var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
                var root = (DrawerGestureLayout) content.getChildAt(0);
                var desktop = (ViewGroup) root.getChildAt(1);
                if (!(desktop.getChildAt(0) instanceof WorkspacePager pager)) return;
                layoutState.set("pager=" + pager.getWidth() + "x" + pager.getHeight() +
                    ", shown=" + pager.isShown() + ", requested=" + pager.isLayoutRequested());
                if (pager.getWidth() == 0 || pager.getHeight() == 0 || pager.isLayoutRequested()) return;
                for (int i = 0; i < pager.getChildCount(); i++) {
                    View page = pager.getChildAt(i);
                    if (page.getHeight() == 0 || page.isLayoutRequested()) {
                        layoutState.set(layoutState.get() + ", page=" + page.getWidth() + "x" + page.getHeight());
                        return;
                    }
                }
                laidOut.set(true);
            });
            if (laidOut.get()) break;
            SystemClock.sleep(32);
        } while (SystemClock.uptimeMillis() < deadline);
        assertTrue("Workspace did not finish its asynchronous layout: " + layoutState.get(), laidOut.get());
        instrumentation.runOnMainSync(() -> {
            var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            var root = (DrawerGestureLayout) content.getChildAt(0);
            var desktop = (ViewGroup) root.getChildAt(1);
            assertTrue("A header still consumes workspace height", desktop.getChildAt(0) instanceof WorkspacePager);
            var pager = (WorkspacePager) desktop.getChildAt(0);
            assertEquals(root.getWidth() - desktop.getPaddingLeft() - desktop.getPaddingRight(), pager.getWidth());
            assertTrue("Workspace height is too small", pager.getHeight() > root.getHeight() * .6f);
            for (int i = 0; i < pager.getChildCount(); i++) {
                if (!(pager.getChildAt(i) instanceof WorkspaceGrid grid)) continue; // Dedicated widget page.
                assertEquals(pager.getHeight(), grid.getHeight());
                assertTrue(grid.getRows() >= 2);
                for (int j = 0; j < grid.getChildCount(); j++) {
                    View cell = grid.getChildAt(j);
                    assertTrue(cell.getBottom() <= grid.getHeight() - grid.getPaddingBottom());
                    assertTrue(cell.getTop() >= grid.getPaddingTop());
                }
            }
        });
    }
    @Test public void springCanBeClosedFromItsFrameCallback() throws Exception {
        var done = new CountDownLatch(1);
        var spring = new AtomicReference<NativeSpring>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            spring.set(new NativeSpring(value -> {
                if (value > 0f) { spring.get().close(); done.countDown(); }
                return kotlin.Unit.INSTANCE;
            }));
            spring.get().animateTo(1f);
        });
        assertTrue("No frame callback", done.await(2, TimeUnit.SECONDS));
    }
    @Test public void pageAnimationCanBeGrabbedAndReversedWithoutJump() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var pager = new AtomicReference<WorkspacePager>();
        instrumentation.runOnMainSync(() -> {
            var p = new WorkspacePager(activity.getActivity()); pager.set(p);
            p.addView(new View(activity.getActivity()), new FrameLayout.LayoutParams(-1, -1));
            p.addView(new View(activity.getActivity()), new FrameLayout.LayoutParams(-1, -1));
            p.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            p.layout(0, 0, 800, 800); p.setPage(0, false); p.setPage(1, true);
        });
        SystemClock.sleep(65);
        instrumentation.runOnMainSync(() -> {
            var p = pager.get();
            float before = p.getChildAt(0).getTranslationX();
            assertTrue("No intermediate animation frame", before < 0 && before > -800);
            long time = SystemClock.uptimeMillis();
            var down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, 100, 400, 0);
            p.dispatchTouchEvent(down); down.recycle();
            assertEquals("Grabbing a page jumped its position", before, p.getChildAt(0).getTranslationX(), .1f);
            var move = MotionEvent.obtain(time, time + 100, MotionEvent.ACTION_MOVE, 500, 400, 0);
            p.dispatchTouchEvent(move); move.recycle();
            var up = MotionEvent.obtain(time, time + 200, MotionEvent.ACTION_UP, 750, 400, 0);
            p.dispatchTouchEvent(up); up.recycle();
        });
        SystemClock.sleep(700);
        instrumentation.runOnMainSync(() -> {
            assertEquals(0, pager.get().getCurrentPage());
            assertEquals(0f, pager.get().getChildAt(0).getTranslationX(), .5f);
            pager.get().releaseResources();
        });
    }
    @Test public void adaptiveIconMatchesPlatformArtworkAndMask() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var adaptive = new AdaptiveIconDrawable(new ColorDrawable(Color.BLUE), new Drawable() {
                @Override public void draw(Canvas canvas) {
                    Rect b = getBounds();
                    var paint = new android.graphics.Paint();
                    paint.setColor(Color.RED);
                    canvas.drawRect(b.left + b.width() * .36f, b.top + b.height() * .36f,
                        b.left + b.width() * .64f, b.top + b.height() * .64f, paint);
                }
                @Override public void setAlpha(int alpha) {}
                @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
                @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
            });
            var rendered = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
            var expected = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
            var view = new AppIconView(activity.getActivity(), adaptive, false);
            view.layout(0, 0, 120, 120);
            view.draw(new Canvas(rendered));
            adaptive.setBounds(0, 0, 120, 120);
            adaptive.draw(new Canvas(expected));
            assertTrue("Launcher changed adaptive artwork/mask", expected.sameAs(rendered));
            rendered.recycle(); expected.recycle();
        });
    }
    @Test public void horizontalPagesFollowFingerAndSwipeBothWays() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var pager = new AtomicReference<WorkspacePager>();
        instrumentation.runOnMainSync(() -> {
            var view = new WorkspacePager(activity.getActivity());
            pager.set(view);
            view.addView(new View(activity.getActivity()), new FrameLayout.LayoutParams(-1, -1));
            view.addView(new View(activity.getActivity()), new FrameLayout.LayoutParams(-1, -1));
            view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, 800, 800);
            view.setPage(0, false);
            sendHorizontal(view, 700, 100);
            assertTrue("Page did not follow the finger", view.getChildAt(0).getTranslationX() < -400);
        });
        SystemClock.sleep(700);
        instrumentation.runOnMainSync(() -> {
            assertEquals(1, pager.get().getCurrentPage());
            assertEquals(0f, pager.get().getChildAt(1).getTranslationX(), .5f);
            sendHorizontal(pager.get(), 100, 700);
        });
        SystemClock.sleep(700);
        instrumentation.runOnMainSync(() -> {
            assertEquals(0, pager.get().getCurrentPage());
            assertEquals(0f, pager.get().getChildAt(0).getTranslationX(), .5f);
            pager.get().releaseResources();
        });
    }
    private static void sendHorizontal(View view, float start, float end) {
        long time = SystemClock.uptimeMillis();
        for (int i = 0; i <= 2; i++) {
            var event = MotionEvent.obtain(time, time + i * 150,
                i == 0 ? MotionEvent.ACTION_DOWN : i == 2 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE,
                start + (end - start) * i / 2, 400f, 0);
            view.dispatchTouchEvent(event); event.recycle();
        }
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
    @Test public void nonQuickstepCannotUseInputRelay() throws Exception {
        Context caller = InstrumentationRegistry.getInstrumentation().getContext();
        var done = new CountDownLatch(1);
        var rejected = new java.util.concurrent.atomic.AtomicBoolean();
        var connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                try { IQuickstepRelay.Stub.asInterface(binder).getInputSession(); }
                catch (SecurityException expected) { rejected.set(true); }
                catch (android.os.RemoteException failed) { /* Transport errors are not identity checks. */ }
                finally { done.countDown(); }
            }
            @Override public void onServiceDisconnected(ComponentName name) {}
        };
        var intent = new Intent().setComponent(new ComponentName(
            "dev.ioncher.launcher", "dev.ioncher.launcher.bridge.QuickstepRelayService"));
        try {
            assertTrue("Input service did not bind or reject caller", caller.bindService(
                intent, connection, Context.BIND_AUTO_CREATE));
            try {
                assertTrue("No input Binder callback", done.await(5, TimeUnit.SECONDS));
                assertTrue("Input service accepted app UID", rejected.get());
            } finally { caller.unbindService(connection); }
        } catch (SecurityException expected) {
            // Manifest MONITOR_INPUT also blocks an ordinary app at binding.
        }
    }
}
