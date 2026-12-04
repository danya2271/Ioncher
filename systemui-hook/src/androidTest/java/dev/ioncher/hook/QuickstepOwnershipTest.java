package dev.ioncher.hook;

import android.content.Context;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.android.quickstep.*;
import com.android.quickstep.inputconsumers.OtherActivityInputConsumer;
import com.android.systemui.shared.system.*;
import dev.ioncher.bridge.IQuickstepInput;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QuickstepOwnershipTest {
    static final class RecordingRuntime implements HookRuntime {
        final Map<Method, Before> before = new HashMap<>();
        final Map<Constructor<?>, Before> constructors = new HashMap<>();
        @Override public void before(Method method, Before callback) { before.put(method, callback); }
        @Override public void beforeConstructor(Constructor<?> ctor, Before callback) { constructors.put(ctor, callback); }
        @Override public void afterSuccess(Method method, After callback) {}
    }
    static final class Input extends IQuickstepInput.Stub {
        int admissions, updates, overview;
        long admit = 42;
        @Override public int getProtocolVersion() { return Protocol.VERSION; }
        @Override public long beginGesture(float x, float y, long time, IBinder lifetime) { admissions++; return admit; }
        @Override public void updateGesture(long id, int action, float x, float y, long time) { updates++; }
        @Override public void overviewInput(long id, int action, float x, float y, long down, long time) { overview++; }
    }
    static final class Fixture {
        final RecordingRuntime runtime = new RecordingRuntime();
        final Input input = new Input();
        final InputMonitorCompat monitor = new InputMonitorCompat();
        final QuickstepHooks hook = new QuickstepHooks(runtime);
        final OtherActivityInputConsumer consumer;
        final Method motion;
        final long down = SystemClock.uptimeMillis();
        final float x = 300, y;
        Fixture(boolean connected, boolean running) throws Exception {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            hook.install(InstrumentationRegistry.getInstrumentation().getContext().getClassLoader());
            Field ctx = QuickstepHooks.class.getDeclaredField("context"); ctx.setAccessible(true); ctx.set(hook, context);
            Field remote = QuickstepHooks.class.getDeclaredField("input"); remote.setAccessible(true);
            remote.set(hook, connected ? input : null);
            var manager = new TaskAnimationManager(); manager.running = running;
            assertEquals("Constructor contract not installed", 1, runtime.constructors.size());
            Constructor<?> constructor = runtime.constructors.keySet().iterator().next();
            Object[] args = {context, new RecentsAnimationDeviceState(), manager, new GestureState(), false,
                (java.util.function.Consumer<OtherActivityInputConsumer>) ignored -> {}, monitor,
                new InputChannelCompat.InputEventReceiver(), false, null};
            runtime.constructors.get(constructor).invoke(null, args);
            consumer = (OtherActivityInputConsumer) constructor.newInstance(args);
            motion = OtherActivityInputConsumer.class.getMethod("onMotionEvent", MotionEvent.class);
            y = context.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds().height() - 4;
        }
        void event(int action, float dx, float dy, int dt) throws Exception {
            MotionEvent event = MotionEvent.obtain(down, down + dt, action, x + dx, y + dy, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                HookRuntime.Decision decision = runtime.before.get(motion).invoke(consumer, new Object[]{event});
                if (!decision.skipOriginal()) consumer.onMotionEvent(event);
            } finally { event.recycle(); }
        }
    }
    private static void main(Checked runnable) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try { runnable.run(); } catch (Exception error) { throw new AssertionError(error); }
        });
    }
    interface Checked { void run() throws Exception; }
    @Test public void horizontalQuickSwitchBothWaysCallsStockWithOneDown() {
        main(() -> {
            for (int sign : new int[]{-1, 1}) {
                Fixture f = new Fixture(true, false);
                f.event(0, 0, 0, 0); f.event(2, sign * 40, -2, 30);
                f.event(2, sign * 200, -100, 60); f.event(1, sign * 300, -100, 90);
                assertEquals(List.of(0, 2, 2, 1), f.consumer.events);
                assertEquals(1, f.consumer.starts);
                assertEquals(0, f.input.admissions);
                assertEquals(0, f.monitor.pilfers);
            }
        });
    }
    @Test public void verticalClaimsAfterSlopWithoutStartingStockAnimation() {
        main(() -> {
            Fixture f = new Fixture(true, false);
            f.event(0, 0, 0, 0); f.event(2, 0, -5, 10);
            assertEquals(0, f.input.admissions);
            f.event(2, 0, -60, 30); f.event(1, 0, -200, 60);
            assertEquals(List.of(0, 2), f.consumer.events);
            assertEquals(0, f.consumer.starts);
            assertEquals(1, f.input.admissions);
            assertEquals(2, f.input.updates);
            assertEquals(1, f.monitor.pilfers);
            assertEquals(1, f.consumer.completions);
            assertEquals(1, f.consumer.cleanups);
        });
    }
    @Test public void refusedAdmissionAndMissingClientRetainStock() {
        main(() -> {
            for (boolean connected : new boolean[]{false, true}) {
                Fixture f = new Fixture(connected, false); f.input.admit = 0;
                f.event(0, 0, 0, 0); f.event(2, 0, -60, 30); f.event(1, 0, -200, 60);
                assertEquals(List.of(0, 2, 1), f.consumer.events);
                assertEquals(1, f.consumer.starts);
                assertEquals(0, f.input.updates);
            }
        });
    }
    @Test public void tapAndStockContinuationAreNeverClaimed() {
        main(() -> {
            Fixture f = new Fixture(true, false);
            f.event(0, 0, 0, 0); f.event(1, 0, 0, 20);
            assertEquals(0, f.input.admissions); assertEquals(0, f.consumer.starts);
            f = new Fixture(true, true);
            f.event(0, 0, 0, 0); f.event(2, 0, -60, 30); f.event(1, 0, -200, 60);
            assertEquals(0, f.input.admissions); assertEquals(List.of(0, 2, 1), f.consumer.events);
        });
    }
    @Test public void originalExceptionsAreNotSwallowedOrRetried() {
        main(() -> {
            Fixture f = new Fixture(true, false); f.consumer.throwOnMove = true;
            f.event(0, 0, 0, 0);
            assertThrows(IllegalStateException.class, () -> f.event(2, 100, -1, 30));
            assertEquals(List.of(0, 2), f.consumer.events);
        });
    }
}
