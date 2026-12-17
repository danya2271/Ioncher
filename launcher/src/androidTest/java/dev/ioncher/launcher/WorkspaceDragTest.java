package dev.ioncher.launcher;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.GridLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.model.AppEntry;
import dev.ioncher.launcher.model.AppRepository;
import dev.ioncher.launcher.model.WorkspaceStore;
import dev.ioncher.launcher.ui.WorkspaceGrid;
import dev.ioncher.launcher.ui.WorkspacePager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkspaceDragTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);
    static Object field(Object receiver, String name) throws Exception {
        Field field = receiver.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(receiver);
    }
    static void invoke(Object receiver, String name) throws Exception {
        Method method = receiver.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(receiver);
    }
    interface Checked { void run() throws Exception; }
    static void main(Checked action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try { action.run(); } catch (Exception error) { throw new AssertionError(error); }
        });
    }
    static void touch(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            assertTrue(InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .injectInputEvent(event, true));
        } finally { event.recycle(); }
    }
    private Rect libraryReady() throws Exception {
        Rect bounds = new Rect();
        var ready = new java.util.concurrent.atomic.AtomicBoolean();
        long deadline = SystemClock.uptimeMillis() + 4000;
        do {
            main(() -> {
                GridLayout library = (GridLayout) field(activity.getActivity(), "drawerGrid");
                var root = (dev.ioncher.launcher.ui.DrawerGestureLayout) field(activity.getActivity(), "root");
                ready.set(root.getProgress() >= .98f && library.getChildCount() > 0 &&
                    library.getChildAt(0).getGlobalVisibleRect(bounds));
            });
            if (ready.get()) return bounds;
            SystemClock.sleep(32);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Library did not finish opening/loading within four seconds");
    }
    private boolean menuVisible() throws Exception {
        return field(field(activity.getActivity(), "iconMenu"), "overlay") != null;
    }
    private void assertHeld() {
        main(() -> {
            assertTrue("Holding must open the tile menu", menuVisible());
            assertNull("Hold without motion started a drag", field(activity.getActivity(), "drag"));
        });
    }
    private void assertMoving() {
        main(() -> {
            assertFalse("Menu stayed over the drag", menuVisible());
            assertNotNull("Motion did not pick up held tile", field(activity.getActivity(), "drag"));
        });
    }
    @Test public void heldWorkspaceIconCanSwapAndMoveToANewPageInOneStream() throws Exception {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var original = new ArrayList<>(new WorkspaceStore(target).getHome());
        var apps = new AppRepository(target).load();
        String first = apps.get(0).getKey(), second = apps.get(1).getKey();
        try {
            SystemClock.sleep(650);
            main(() -> {
                var store = (WorkspaceStore) field(activity.getActivity(), "store");
                store.setHome(new ArrayList<>(List.of(first, second)));
                invoke(activity.getActivity(), "saveWorkspace");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Rect a = new Rect(), b = new Rect();
            int[] edge = new int[1], size = new int[1];
            main(() -> {
                var pager = (WorkspacePager) field(activity.getActivity(), "pager");
                pager.setPage(pager.getChildCount() - 1, false);
                var grid = (WorkspaceGrid) pager.getChildAt(pager.getCurrentPage());
                assertTrue(grid.getChildAt(0).getGlobalVisibleRect(a));
                assertTrue(grid.getChildAt(1).getGlobalVisibleRect(b));
                edge[0] = pager.getWidth() - 8;
                size[0] = grid.getRows() * grid.getColumns();
            });
            long down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, a.centerX(), a.centerY());
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 220);
            assertHeld();
            touch(down, MotionEvent.ACTION_MOVE, a.centerX() + 1, a.centerY());
            assertHeld();
            touch(down, MotionEvent.ACTION_MOVE, b.centerX(), b.centerY());
            assertMoving();
            touch(down, MotionEvent.ACTION_UP, b.centerX(), b.centerY());
            SystemClock.sleep(300);
            assertEquals(List.of(second, first), new WorkspaceStore(target).getHome());
            down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, b.centerX(), b.centerY());
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 220);
            assertHeld();
            touch(down, MotionEvent.ACTION_MOVE, edge[0], b.centerY());
            assertMoving();
            SystemClock.sleep(1100);
            touch(down, MotionEvent.ACTION_MOVE, a.centerX(), a.centerY());
            touch(down, MotionEvent.ACTION_UP, a.centerX(), a.centerY());
            SystemClock.sleep(300);
            var placed = new WorkspaceStore(target).getHome();
            assertEquals(first, placed.get(size[0]));
            assertEquals(second, placed.get(0));
            assertEquals(1, placed.stream().filter(first::equals).count());
        } finally {
            main(() -> {
                var store = (WorkspaceStore) field(activity.getActivity(), "store");
                store.setHome(original); invoke(activity.getActivity(), "saveWorkspace");
            });
        }
    }
    @Test public void libraryLongPressDropsIntoChosenCellAndSurvivesRecreation() throws Exception {
        var target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        List<AppEntry> apps = new AppRepository(target).load();
        AppEntry app = apps.get(0);
        AtomicReference<List<String>> original = new AtomicReference<>();
        try {
            SystemClock.sleep(600); // Wait for the asynchronous catalog, not a competing gesture.
            main(() -> {
                WorkspaceStore store = (WorkspaceStore) field(activity.getActivity(), "store");
                original.set(new ArrayList<>(store.getHome()));
                store.getHome().removeIf(app.getKey()::equals);
                invoke(activity.getActivity(), "saveWorkspace");
                invoke(activity.getActivity(), "openDrawer");
            });
            SystemClock.sleep(650);
            Rect start = libraryReady();
            main(() -> {
                GridLayout library = (GridLayout) field(activity.getActivity(), "drawerGrid");
                View tile = library.getChildAt(0);
                assertEquals(app.getLabel(), tile.getContentDescription().toString());
                assertTrue(tile.getGlobalVisibleRect(start));
            });
            long down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, start.centerX(), start.centerY());
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 200);
            assertHeld();
            touch(down, MotionEvent.ACTION_MOVE, start.centerX() + start.width() / 2f, start.centerY());
            assertMoving();
            final float[] destination = new float[2];
            final int[] slot = new int[1];
            main(() -> {
                WorkspacePager pager = (WorkspacePager) field(activity.getActivity(), "pager");
                WorkspaceGrid grid = (WorkspaceGrid) pager.getChildAt(pager.getCurrentPage());
                slot[0] = grid.getColumns() * 2 + 1;
                Rect cell = grid.cellBounds(slot[0]);
                int[] origin = new int[2]; grid.getLocationOnScreen(origin);
                destination[0] = origin[0] + cell.centerX();
                destination[1] = origin[1] + cell.centerY();
            });
            for (int i = 1; i <= 12; i++) {
                float p = i / 12f;
                touch(down, MotionEvent.ACTION_MOVE,
                    start.centerX() + (destination[0] - start.centerX()) * p,
                    start.centerY() + (destination[1] - start.centerY()) * p);
                SystemClock.sleep(16);
            }
            touch(down, MotionEvent.ACTION_UP, destination[0], destination[1]);
            SystemClock.sleep(500);
            main(() -> {
                WorkspaceStore store = (WorkspaceStore) field(activity.getActivity(), "store");
                assertEquals("Drop did not preserve the chosen cell", app.getKey(), store.getHome().get(slot[0]));
                assertEquals(1L, store.getHome().stream().filter(app.getKey()::equals).count());
                assertNull(field(activity.getActivity(), "drag"));
            });
            WorkspaceStore restored = new WorkspaceStore(target);
            assertEquals(app.getKey(), restored.getHome().get(slot[0]));
            main(() -> activity.getActivity().recreate());
            SystemClock.sleep(650);
            assertEquals(app.getKey(), new WorkspaceStore(target).getHome().get(slot[0]));
        } finally {
            // Keep the pre-test workspace even when input injection or an assertion fails.
            if (original.get() != null) {
                WorkspaceStore restored = new WorkspaceStore(target);
                restored.setHome(new ArrayList<>(original.get()));
                restored.save();
            }
        }
    }
    @Test public void droppingOutsideWorkspaceCancelsWithoutChangingHome() throws Exception {
        SystemClock.sleep(600);
        var original = new AtomicReference<List<String>>();
        main(() -> {
            WorkspaceStore store = (WorkspaceStore) field(activity.getActivity(), "store");
            original.set(new ArrayList<>(store.getHome()));
            invoke(activity.getActivity(), "openDrawer");
        });
        SystemClock.sleep(650);
        Rect start = libraryReady();
        main(() -> {
            GridLayout library = (GridLayout) field(activity.getActivity(), "drawerGrid");
            assertTrue(library.getChildAt(0).getGlobalVisibleRect(start));
        });
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, start.centerX(), start.centerY());
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 200);
        assertHeld();
        touch(down, MotionEvent.ACTION_MOVE, 100, 12);
        touch(down, MotionEvent.ACTION_UP, 100, 12);
        SystemClock.sleep(300);
        main(() -> {
            WorkspaceStore store = (WorkspaceStore) field(activity.getActivity(), "store");
            assertEquals(original.get(), store.getHome());
            assertNull(field(activity.getActivity(), "drag"));
            assertFalse(menuVisible());
        });
    }
}
