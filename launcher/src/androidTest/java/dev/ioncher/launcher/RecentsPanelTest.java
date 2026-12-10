package dev.ioncher.launcher;

import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.ui.RecentsPanel;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RecentsPanelTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);
    private void event(RecentsPanel panel, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        try { panel.dispatchTouchEvent(event); } finally { event.recycle(); }
    }
    private Bundle task(int id) {
        var task = new Bundle();
        task.putInt("taskId", id); task.putString("package", "test." + id);
        task.putParcelable("bounds", new Rect(0, 0, 1080, 2400));
        return task;
    }
    @Test public void emptyAreaAndHomeGestureExitBothOverviewsWithoutLaunchingOrDismissing() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            var panel = new RecentsPanel(activity.getActivity());
            var parent = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            parent.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            int width = parent.getWidth(), height = parent.getHeight();
            panel.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, width, height);
            var homes = new AtomicInteger();
            var selected = new AtomicInteger();
            var dismissed = new AtomicInteger();
            try {
                for (boolean history : new boolean[]{false, true}) for (boolean swipe : new boolean[]{false, true}) {
                    int before = homes.get();
                    kotlin.jvm.functions.Function1<Integer, kotlin.Unit> choose = id -> {
                        selected.incrementAndGet(); return kotlin.Unit.INSTANCE;
                    };
                    kotlin.jvm.functions.Function0<kotlin.Unit> home = () -> {
                        homes.incrementAndGet(); return kotlin.Unit.INSTANCE;
                    };
                    if (history) panel.showHistory(List.of(task(40), task(41)), choose,
                        id -> { dismissed.incrementAndGet(); return kotlin.Unit.INSTANCE; },
                        home, ids -> kotlin.Unit.INSTANCE);
                    else panel.show(List.of(task(40), task(41)), choose, home);
                    panel.progress(1);
                    long now = SystemClock.uptimeMillis();
                    float x = width * .5f, y = swipe ? height - 2 : height * .05f;
                    event(panel, now, now, 0, x, y);
                    if (swipe) event(panel, now, now + 100, 2, x, y - height * .1f);
                    event(panel, now, now + 180, 1, x, swipe ? y - height * .15f : y);
                    assertEquals("Overview failed to exit (history=" + history + ", swipe=" + swipe + ")",
                        before + 1, homes.get());
                    assertEquals(0, selected.get()); assertEquals(0, dismissed.get());
                    MotionEvent next = MotionEvent.obtain(now + 200, now + 200, 0, x, y, 0);
                    try { assertFalse("Closing panel blocked next HOME tap", panel.dispatchTouchEvent(next)); }
                    finally { next.recycle(); }
                    panel.closeOverview();
                    assertEquals("HOME action repeated during settlement", before + 1, homes.get());
                }
            } finally { panel.hide(); parent.removeView(panel); }
        });
    }
    @Test public void stackOverlapsAndTappingExposedOlderCardChoosesThatTask() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var reference = new AtomicReference<RecentsPanel>();
        var chosen = new AtomicInteger(-1);
        instrumentation.runOnMainSync(() -> {
            var panel = new RecentsPanel(activity.getActivity());
            reference.set(panel);
            var parent = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            parent.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            panel.show(List.of(task(40), task(41), task(42)), id -> {
                chosen.set(id); return kotlin.Unit.INSTANCE;
            }, () -> kotlin.Unit.INSTANCE);
            panel.progress(1);
        });
        instrumentation.waitForIdleSync();
        var panel = reference.get();
        try {
            instrumentation.runOnMainSync(() -> {
                Rect current = panel.cardBounds(40), older = panel.cardBounds(41);
                assertTrue(older.centerX() < current.centerX());
                assertTrue("Cards do not overlap", older.right > current.left);
                assertTrue("Older card has no depth", older.height() < current.height());
                long now = SystemClock.uptimeMillis();
                float x = (current.left + older.right) / 2f, y = current.centerY();
                event(panel, now, now, 0, x, y); event(panel, now, now + 60, 1, x, y);
            });
            instrumentation.waitForIdleSync();
            assertEquals("Covered card stole front-card tap", 40, chosen.get());
            instrumentation.runOnMainSync(() -> {
                Rect current = panel.cardBounds(40);
                float x = Math.max(2, current.left / 2f), y = current.centerY();
                long now = SystemClock.uptimeMillis();
                event(panel, now, now, 0, x, y);
                event(panel, now, now + 60, 1, x, y);
            });
            instrumentation.waitForIdleSync();
            assertEquals("Exposed older card cannot be selected", 41, chosen.get());
        } finally {
            instrumentation.runOnMainSync(() -> {
                panel.hide(); ((FrameLayout) panel.getParent()).removeView(panel);
            });
        }
    }
    @Test public void horizontalSnapCanBeCaughtAndVerticalDismissRunsExactlyOnce() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var reference = new AtomicReference<RecentsPanel>();
        var selected = new AtomicInteger();
        var dismissed = new AtomicInteger();
        instrumentation.runOnMainSync(() -> {
            var panel = new RecentsPanel(activity.getActivity());
            reference.set(panel);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(panel, new FrameLayout.LayoutParams(-1, -1));
            Bundle[] tasks = new Bundle[3];
            for (int i = 0; i < tasks.length; i++) {
                var task = new Bundle();
                task.putInt("taskId", 40 + i);
                task.putString("package", "test." + i);
                task.putParcelable("bounds", new Rect(0, 0, 1080, 2400));
                tasks[i] = task;
            }
            panel.showHistory(List.of(tasks), id -> { selected.incrementAndGet(); return kotlin.Unit.INSTANCE; },
                id -> { dismissed.incrementAndGet(); panel.removeTask(id); return kotlin.Unit.INSTANCE; },
                () -> kotlin.Unit.INSTANCE, ids -> kotlin.Unit.INSTANCE);
            panel.progress(1);
        });
        instrumentation.waitForIdleSync();
        var panel = reference.get();
        try {
            instrumentation.runOnMainSync(() -> {
                float x = panel.getWidth() * .25f, y = panel.getHeight() * .5f;
                long now = SystemClock.uptimeMillis();
                event(panel, now, now, 0, x, y);
                event(panel, now, now + 40, 2, x + panel.getWidth() * .15f, y);
                event(panel, now, now + 150, 2, x + panel.getWidth() * .4f, y);
                event(panel, now, now + 200, 1, x + panel.getWidth() * .4f, y);
                Rect before = panel.cardBounds(40);
                event(panel, now + 210, now + 210, 0, panel.getWidth() * .5f, y);
                assertEquals("Catching snap reset the card", before, panel.cardBounds(40));
                event(panel, now + 210, now + 215, 3, panel.getWidth() * .5f, y);
            });
            Thread.sleep(800);
            instrumentation.runOnMainSync(() -> {
                Rect card = panel.cardBounds(41);
                assertNotNull(card);
                assertEquals(panel.getWidth() / 2f, card.exactCenterX(), 2f);
                Rect newer = panel.cardBounds(40), older = panel.cardBounds(42);
                assertTrue("Newer right card shrank behind selected card",newer.height()>card.height());
                assertTrue("Older left card did not retreat",older.height()<card.height());
                assertTrue("Newer card must be displaced to the right",newer.centerX()>card.centerX());
                assertEquals("Swipe launched a card", 0, selected.get());
                long now = SystemClock.uptimeMillis();
                event(panel, now, now, 0, card.centerX(), card.centerY());
                event(panel, now, now + 50, 2, card.centerX(), card.centerY() - card.height() * .1f);
                event(panel, now, now + 180, 2, card.centerX(), card.centerY() - card.height() * .4f);
                event(panel, now, now + 220, 1, card.centerX(), card.centerY() - card.height() * .4f);
            });
            Thread.sleep(800);
            instrumentation.runOnMainSync(() -> {
                assertNull(panel.cardBounds(41));
                assertEquals(1, dismissed.get());
                assertEquals(0, selected.get());
            });
        } finally {
            instrumentation.runOnMainSync(() -> {
                panel.hide();
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(panel);
            });
        }
    }
    @Test public void homeOverviewRisesAndGrowsBeforeSettling() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            RecentsPanel panel = new RecentsPanel(activity.getActivity());
            panel.layout(0, 0, 1080, 1920);
            panel.showHistory(List.of(task(40)), id -> kotlin.Unit.INSTANCE, id -> kotlin.Unit.INSTANCE,
                () -> kotlin.Unit.INSTANCE, ids -> kotlin.Unit.INSTANCE);
            Rect first = panel.cardBounds(40);
            assertEquals(0f, panel.getAlpha(), 0f);
            panel.progress(.5f);
            Rect middle = panel.cardBounds(40);
            assertTrue(panel.getAlpha() > 0f && panel.getAlpha() < 1f);
            panel.progress(1f);
            Rect last = panel.cardBounds(40);
            assertTrue(first.centerY() > middle.centerY() && middle.centerY() > last.centerY());
            assertTrue(first.width() < middle.width() && middle.width() < last.width());
            panel.hide();
        });
    }
    @Test public void adoptedLiveCardCanBeDismissedAndRemainingCardsReflowWithoutASnap() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var ref = new AtomicReference<RecentsPanel>();
        var dismissed = new java.util.concurrent.LinkedBlockingQueue<Integer>();
        instrumentation.runOnMainSync(() -> {
            var panel = new RecentsPanel(activity.getActivity());
            ref.set(panel);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(panel, new FrameLayout.LayoutParams(-1, -1));
            Bundle live = task(40); live.putBoolean("live", true);
            panel.showHistory(List.of(live, task(41), task(42)), id -> kotlin.Unit.INSTANCE,
                id -> { fail("Live controller must not dismiss a task"); return kotlin.Unit.INSTANCE; },
                () -> kotlin.Unit.INSTANCE, ids -> kotlin.Unit.INSTANCE);
            panel.progress(1);
            Rect before = panel.cardBounds(40);
            panel.adoptHistory(List.of(task(40), task(41), task(42)), id -> kotlin.Unit.INSTANCE,
                id -> { dismissed.add(id); return kotlin.Unit.INSTANCE; }, () -> kotlin.Unit.INSTANCE,
                ids -> kotlin.Unit.INSTANCE);
            assertEquals(before, panel.cardBounds(40));
        });
        instrumentation.waitForIdleSync();
        var panel = ref.get();
        try {
            instrumentation.runOnMainSync(() -> {
                Rect card = panel.cardBounds(40);
                long now = SystemClock.uptimeMillis();
                int[] origin = new int[2]; panel.getLocationOnScreen(origin);
                float x = card.centerX() - origin[0], y = card.centerY() - origin[1];
                event(panel, now, now, 0, x, y);
                event(panel, now, now + 40, 2, x, y - card.height() * .1f);
                event(panel, now, now + 100, 2, x, y - card.height() * .4f);
                event(panel, now, now + 130, 1, x, y - card.height() * .4f);
            });
            assertEquals(Integer.valueOf(40), dismissed.poll(2, java.util.concurrent.TimeUnit.SECONDS));
            WorkspaceDragTest.main(() -> {
                Rect before = panel.cardBounds(41), older = panel.cardBounds(42);
                panel.removeTask(40);
                assertEquals("First reflow frame moved the next card", before, panel.cardBounds(41));
                assertEquals(older, panel.cardBounds(42));
                var motion = (dev.ioncher.launcher.motion.FrameMotion) WorkspaceDragTest.field(panel, "reflow");
                long start = (Long) WorkspaceDragTest.field(motion, "start");
                motion.doFrame(start + 100_000_000);
                Rect middle = panel.cardBounds(41);
                assertTrue(middle.centerX() > before.centerX() && middle.centerX() < panel.getWidth() / 2);
                motion.doFrame(start + 250_000_000);
                assertEquals(panel.getWidth() / 2f, panel.cardBounds(41).exactCenterX(), 2f);
                motion.close();
            });
        } finally {
            instrumentation.runOnMainSync(() -> { panel.hide(); ((FrameLayout) panel.getParent()).removeView(panel); });
        }
    }
    @Test public void forwardedConsumerTapReachesHomeWhileOverviewIsReturning() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var frame = new AtomicReference<FrameLayout>();
        var overlay = new AtomicReference<RecentsPanel>();
        var clicked = new AtomicInteger();
        instrumentation.runOnMainSync(() -> {
            var parent = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            var home = new FrameLayout(activity.getActivity()); frame.set(home);
            var icon = new android.view.View(activity.getActivity());
            icon.setOnClickListener(v -> clicked.incrementAndGet());
            home.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            var panel = new RecentsPanel(activity.getActivity()); overlay.set(panel);
            home.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            parent.addView(home, new FrameLayout.LayoutParams(-1, -1));
            panel.show(List.of(task(40)), id -> kotlin.Unit.INSTANCE, () -> kotlin.Unit.INSTANCE);
            panel.progress(1);
            panel.closeOverview();
        });
        instrumentation.waitForIdleSync();
        try {
            instrumentation.runOnMainSync(() -> {
                var home = frame.get(); var panel = overlay.get();
                int[] xy = new int[2]; home.getLocationOnScreen(xy);
                long now = SystemClock.uptimeMillis();
                for (int action : new int[]{0, 1}) {
                    MotionEvent event = MotionEvent.obtain(now, now + action * 60, action,
                        xy[0] + home.getWidth() * .5f, xy[1] + home.getHeight() * .5f, 0);
                    try { panel.input(event); } finally { event.recycle(); }
                }
            });
            instrumentation.waitForIdleSync();
            assertEquals("System overview consumer swallowed the next HOME icon tap", 1, clicked.get());
        } finally {
            instrumentation.runOnMainSync(() -> {
                overlay.get().hide(); ((FrameLayout) frame.get().getParent()).removeView(frame.get());
            });
        }
    }
}
