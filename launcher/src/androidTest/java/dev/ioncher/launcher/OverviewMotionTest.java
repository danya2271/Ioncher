package dev.ioncher.launcher;

import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.launcher.ui.RecentsPanel;
import dev.ioncher.launcher.motion.FrameMotion;
import dev.ioncher.launcher.motion.MotionTiming;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OverviewMotionTest {
    @Test public void cardDoesNotJumpBetweenPublicationAndFirstLayout() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            var panel = new RecentsPanel(instrumentation.getTargetContext());
            int width = panel.getResources().getDisplayMetrics().widthPixels;
            int height = panel.getResources().getDisplayMetrics().heightPixels;
            Bundle task = new Bundle();
            task.putInt("taskId", 42);
            task.putString("package", "com.android.settings");
            task.putParcelable("bounds", new Rect(0, 0, width, height));
            panel.show(List.of(task), id -> kotlin.Unit.INSTANCE, () -> kotlin.Unit.INSTANCE);
            Rect first = panel.cardBounds(42);
            assertNotNull(first);
            panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, width, height);
            assertEquals(first, panel.cardBounds(42));
            panel.hide();
        });
    }
    @Test public void finiteMotionCompletesAndCanCloseFromItsOwnFrame() throws Exception {
        var completed = new CountDownLatch(1);
        var motion = new AtomicReference<FrameMotion>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            motion.set(new FrameMotion(value -> {
                if (value == 1f) { motion.get().close(); completed.countDown(); }
                return kotlin.Unit.INSTANCE;
            }));
            motion.get().start(120, time -> MotionTiming.INSTANCE.emphasized(time));
        });
        assertTrue("Finite animation did not deliver its terminal frame", completed.await(2, TimeUnit.SECONDS));
    }
    @Test public void windowFrameClockKeepsRunningWhenTheUiLooperIsBusy() throws Exception {
        var thread = new android.os.HandlerThread("MotionRegression");
        thread.start();
        var handler = new android.os.Handler(thread.getLooper());
        var started = new CountDownLatch(1);
        var completed = new CountDownLatch(1);
        var completedDuringUiWork = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            handler.post(() -> {
                FrameMotion motion = new FrameMotion(value -> {
                    if (value == 1f) completed.countDown();
                    return kotlin.Unit.INSTANCE;
                });
                motion.start(100, time -> MotionTiming.INSTANCE.emphasized(time));
                started.countDown();
            });
            assertTrue(started.await(1, TimeUnit.SECONDS));
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                SystemClock.sleep(300);
                completedDuringUiWork.set(completed.getCount() == 0);
            });
            assertTrue("A blocked ViewRoot starved the window frame clock", completedDuringUiWork.get());
        } finally { thread.quitSafely(); }
    }
}
