package dev.ioncher.launcher;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.ui.DrawerGestureLayout;
import dev.ioncher.launcher.ui.WorkspacePager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MotionGestureTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);

    @Test public void sheetFollowsFingerOneToOneAndCancelRestoresClosedState() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var root = new DrawerGestureLayout(activity.getActivity());
            var child = new View(activity.getActivity());
            child.setOnClickListener(view -> fail("Drag became a click"));
            root.addView(child, new FrameLayout.LayoutParams(-1, -1));
            layout(root);
            root.setCanSwipe((y, dy) -> true);
            root.setDrag(value -> { root.setProgress(value); return kotlin.Unit.INSTANCE; });
            root.setRelease((value, velocity) -> { root.setProgress(value); return kotlin.Unit.INSTANCE; });
            long time = SystemClock.uptimeMillis();
            touch(root, time, 0, MotionEvent.ACTION_DOWN, 400, 700);
            touch(root, time, 30, MotionEvent.ACTION_MOVE, 400, 550);
            float before = root.getProgress();
            touch(root, time, 60, MotionEvent.ACTION_MOVE, 400, 450);
            assertEquals("Sheet outran the finger", 100f, (root.getProgress() - before) * 800, .01f);
            touch(root, time, 90, MotionEvent.ACTION_CANCEL, 400, 450);
            assertEquals("Cancel left sheet partially open", 0f, root.getProgress(), .001f);
        });
    }
    @Test public void childScrollingDoesNotFreezeTheDrawerSpring() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var root = new DrawerGestureLayout(activity.getActivity());
            var held = new AtomicBoolean();
            root.setHold(() -> { held.set(true); return kotlin.Unit.INSTANCE; });
            var child = new View(activity.getActivity());
            child.setOnTouchListener((view, event) -> {
                view.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            });
            root.addView(child, new FrameLayout.LayoutParams(-1, -1));
            layout(root);
            long time = SystemClock.uptimeMillis();
            touch(root, time, 0, MotionEvent.ACTION_DOWN, 400, 400);
            touch(root, time, 30, MotionEvent.ACTION_MOVE, 400, 350);
            touch(root, time, 60, MotionEvent.ACTION_UP, 400, 350);
            assertFalse("A child tap/scroll stopped the spring", held.get());
        });
    }
    @Test public void pageOverClickableIconFollowsFingerAfterSlopWithoutClicking() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var pager = new WorkspacePager(activity.getActivity());
            var clicked = new AtomicBoolean();
            for (int i = 0; i < 2; i++) {
                var icon = new View(activity.getActivity());
                icon.setOnClickListener(view -> clicked.set(true));
                pager.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            }
            layout(pager);
            pager.setPage(0, false);
            long time = SystemClock.uptimeMillis();
            int slop = ViewConfiguration.get(activity.getActivity()).getScaledTouchSlop();
            touch(pager, time, 0, MotionEvent.ACTION_DOWN, 700, 400);
            touch(pager, time, 30, MotionEvent.ACTION_MOVE, 700 - slop - 2, 400);
            assertEquals("Page jumped at interception", -2f, pager.getChildAt(0).getTranslationX(), .1f);
            touch(pager, time, 60, MotionEvent.ACTION_MOVE, 600 - slop - 2, 400);
            assertEquals("Page does not track the finger", -102f, pager.getChildAt(0).getTranslationX(), .1f);
            touch(pager, time, 90, MotionEvent.ACTION_CANCEL, 600 - slop - 2, 400);
            assertEquals(0, pager.getCurrentPage());
            assertFalse("Horizontal drag launched an icon", clicked.get());
            pager.releaseResources();
        });
    }
    @Test public void movingPageConsumesTapInsteadOfLaunchingAnIcon() {
        var pager = new java.util.concurrent.atomic.AtomicReference<WorkspacePager>();
        var clicked = new AtomicBoolean();
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            var view = new WorkspacePager(activity.getActivity());
            pager.set(view);
            for (int i = 0; i < 2; i++) {
                var icon = new View(activity.getActivity());
                icon.setOnClickListener(v -> clicked.set(true));
                view.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            }
            layout(view); view.setPage(0, false); view.setPage(1, true);
        });
        SystemClock.sleep(60);
        instrumentation.runOnMainSync(() -> {
            var view = pager.get();
            float before = view.getChildAt(0).getTranslationX();
            assertTrue(before < 0 && before > -800);
            long time = SystemClock.uptimeMillis();
            touch(view, time, 0, MotionEvent.ACTION_DOWN, 400, 400);
            assertEquals(before, view.getChildAt(0).getTranslationX(), .01f);
            touch(view, time, 30, MotionEvent.ACTION_UP, 400, 400);
            assertFalse("Tap on moving page launched an app", clicked.get());
        });
        SystemClock.sleep(650);
        instrumentation.runOnMainSync(() -> {
            assertEquals(-800f, pager.get().getChildAt(0).getTranslationX(), .5f);
            pager.get().releaseResources();
        });
    }
    private static void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 800, 800);
    }
    private static void touch(View view, long start, int elapsed, int action, float x, float y) {
        var event = MotionEvent.obtain(start, start + elapsed, action, x, y, 0);
        view.dispatchTouchEvent(event); event.recycle();
    }
}
