package dev.ioncher.bridge;

import org.junit.Test;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class TransitionLeaseTest {
    @Test public void postsCompletionExactlyOnce() {
        var queue = new ArrayList<Runnable>();
        var count = new AtomicInteger();
        var lease = new TransitionLease(queue::add, reason -> count.incrementAndGet());
        assertTrue(lease.finish(TransitionLease.Reason.TIMEOUT));
        assertFalse(lease.finish(TransitionLease.Reason.CLIENT_DIED));
        assertTrue(lease.isDone());
        assertEquals(0, count.get());
        queue.get(0).run();
        assertEquals(1, count.get());
    }
    @Test public void concurrentDeathAndFinishHaveOneWinner() throws Exception {
        var count = new AtomicInteger();
        var lease = new TransitionLease(Runnable::run, reason -> count.incrementAndGet());
        var start = new CountDownLatch(1);
        var threads = new ArrayList<Thread>();
        for (var reason : TransitionLease.Reason.values()) {
            var thread = new Thread(() -> {
                try { start.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
                lease.finish(reason);
            });
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (var thread : threads) thread.join();
        assertEquals(1, count.get());
    }
}
