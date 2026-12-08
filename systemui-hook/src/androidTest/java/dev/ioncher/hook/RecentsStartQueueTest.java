package dev.ioncher.hook;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Production queue admission with a deterministic executor; no transition is claimed. */
@RunWith(AndroidJUnit4.class)
public class RecentsStartQueueTest {
    private static final class Fixture {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final AtomicBoolean alive = new AtomicBoolean(true);
        final AtomicInteger intents = new AtomicInteger(), launches = new AtomicInteger();
        final List<Throwable> failures = new ArrayList<>();
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        void start(java.util.function.Supplier<PendingIntent> factory) {
            RecentsAccess.enqueueStart(queue::addLast, alive::get, factory,
                ignored -> launches.incrementAndGet(), failures::add);
        }
        PendingIntent intent() {
            intents.incrementAndGet();
            return PendingIntent.getActivity(context, 0x5354,
                new Intent().setClassName(context, context.getPackageName() + ".NotLaunched"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        }
        void drain() { while (!queue.isEmpty()) queue.removeFirst().run(); }
    }
    @Test public void intentIsCreatedOnlyWhenLiveShellEntryExecutes() {
        var f = new Fixture();
        f.start(f::intent);
        assertEquals(0, f.intents.get());
        assertEquals(0, f.launches.get());
        assertEquals(1, f.queue.size());
        f.drain();
        assertEquals(1, f.intents.get());
        assertEquals(1, f.launches.get());
        assertTrue(f.failures.isEmpty());
    }
    @Test public void cancelledSessionNeverCreatesIntentOrLaunches() {
        var f = new Fixture();
        f.start(f::intent);
        f.alive.set(false);
        f.drain();
        assertEquals(0, f.intents.get());
        assertEquals(0, f.launches.get());
        assertTrue(f.failures.isEmpty());
    }
    @Test public void cancellationDuringIntentPreparationCannotLaunch() {
        var f = new Fixture();
        f.start(() -> { PendingIntent intent = f.intent(); f.alive.set(false); return intent; });
        f.drain();
        assertEquals(1, f.intents.get());
        assertEquals(0, f.launches.get());
        assertTrue(f.failures.isEmpty());
    }
    @Test public void failedPreparationReportsRecoveryOnce() {
        var f = new Fixture();
        var error = new IllegalStateException("Intent preparation failed");
        f.start(() -> { throw error; });
        f.drain();
        assertEquals(List.of(error), f.failures);
        assertEquals(0, f.launches.get());
    }
    @Test public void rejectedShellExecutorReportsFailureWithoutPreparingIntent() {
        var f = new Fixture();
        var error = new RejectedExecutionException("Shell stopped");
        RecentsAccess.enqueueStart(action -> { throw error; }, f.alive::get, f::intent,
            ignored -> f.launches.incrementAndGet(), f.failures::add);
        assertEquals(List.of(error), f.failures);
        assertEquals(0, f.intents.get());
        assertEquals(0, f.launches.get());
    }
    @Test public void inlineRecoveryFailureIsNotDeliveredTwiceOrSwallowed() {
        var f = new Fixture();
        var recovery = new IllegalStateException("Recovery callback failed");
        var calls = new AtomicInteger();
        assertSame(recovery, assertThrows(IllegalStateException.class, () ->
            RecentsAccess.enqueueStart(Runnable::run, f.alive::get,
                () -> { throw new IllegalStateException("Preparation failed"); },
                ignored -> fail("Failed preparation launched"), error -> {
                    calls.incrementAndGet();
                    throw recovery;
                })));
        assertEquals(1, calls.get());
    }
    @Test public void missingIntentOrFailedStartReportsRecoveryWithoutRetry() {
        var f = new Fixture();
        f.start(() -> null);
        f.drain();
        assertEquals(1, f.failures.size());
        assertEquals(0, f.launches.get());
        f.failures.clear();
        var startFailure = new ReflectiveOperationException("Shell invocation failed");
        RecentsAccess.enqueueStart(f.queue::addLast, f.alive::get, f::intent, ignored -> {
            f.launches.incrementAndGet();
            throw startFailure;
        }, f.failures::add);
        f.drain();
        assertEquals(List.of(startFailure), f.failures);
        assertEquals(1, f.launches.get());
    }
}
