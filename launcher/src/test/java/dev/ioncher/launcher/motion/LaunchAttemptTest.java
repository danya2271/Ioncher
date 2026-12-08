package dev.ioncher.launcher.motion;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class LaunchAttemptTest {
    @Test public void supersededPendingAttemptCannotDispatchOrClaimButDoesNotCancelLaunchedApp() {
        var pending = new LaunchAttempt();
        assertTrue(pending.cancel()); assertFalse(pending.pending());
        assertFalse(pending.dispatch()); assertFalse(pending.claimResume());
        assertFalse(pending.abortResume()); assertFalse(pending.resumeHandled()); assertFalse(pending.cancel());
        var launched = new LaunchAttempt();assertTrue(launched.dispatch());assertFalse(launched.cancel());
        var claimed = new LaunchAttempt();assertTrue(claimed.claimResume());assertFalse(claimed.cancel());
        assertTrue(claimed.abortResume());
    }
    @Test public void ordinaryDeadlineRejectsLateResumeAndAbort() {
        var attempt = new LaunchAttempt();
        assertTrue(attempt.pending()); assertTrue(attempt.dispatch());
        assertFalse(attempt.claimResume()); assertFalse(attempt.abortResume());
        assertFalse(attempt.dispatch()); assertFalse(attempt.resumeHandled());
    }
    @Test public void claimedResumeExcludesDeadlineAndAbortsOnlyOnce() {
        var attempt = new LaunchAttempt();
        assertTrue(attempt.claimResume()); assertFalse(attempt.pending());
        assertFalse(attempt.dispatch()); assertFalse(attempt.claimResume());
        assertTrue(attempt.abortResume()); assertFalse(attempt.abortResume());
        assertTrue(attempt.resumeHandled()); assertFalse(attempt.dispatch());
    }
    @Test public void racingDeadlineAndResumeHaveExactlyOneWinner() throws Exception {
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int n = 0; n < 200; n++) {
                var attempt = new LaunchAttempt(); var start = new CountDownLatch(1);
                var ordinary = workers.submit(() -> { start.await(); return attempt.dispatch(); });
                var resume = workers.submit(() -> { start.await(); return attempt.claimResume(); });
                start.countDown();
                assertNotEquals(ordinary.get(1, TimeUnit.SECONDS), resume.get(1, TimeUnit.SECONDS));
                assertFalse(attempt.pending());
            }
        } finally { workers.shutdownNow(); }
    }
}
