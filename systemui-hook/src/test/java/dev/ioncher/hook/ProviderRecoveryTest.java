package dev.ioncher.hook;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProviderRecoveryTest {
    @Test public void transientTimeoutRetriesWithBoundedBackoff() {
        var recovery = new ProviderRecovery();
        recovery.eligibility(true);
        long now = 1000;
        for (int i = 0; i < 20; i++) {
            assertTrue(recovery.ready(now));
            recovery.retry(now);
            assertFalse(recovery.ready(now));
            now += 8000;
        }
        recovery.connected();
        assertTrue(recovery.ready(now));
    }
    @Test public void unlockRearmsConnectionButNeverOverridesUnconfirmedCleanup() {
        var recovery = new ProviderRecovery();
        recovery.eligibility(true); recovery.retry(1000);
        recovery.eligibility(false); assertFalse(recovery.ready(10000));
        recovery.eligibility(true); assertTrue(recovery.ready(1001));
        recovery.block(); recovery.eligibility(false); recovery.eligibility(true);
        recovery.connected(); assertFalse(recovery.ready(100000));
    }
    @Test public void retryAndUnlockWaitForConfirmedInputRestoration() {
        var recovery = new ProviderRecovery();recovery.eligibility(true);
        recovery.retry(1000);recovery.restoring();
        assertFalse(recovery.ready(10000));
        recovery.eligibility(false);recovery.eligibility(true);
        assertFalse(recovery.ready(10000));
        recovery.restored();assertTrue(recovery.ready(10000));
        recovery.restoring();recovery.block();recovery.restored();
        assertFalse(recovery.ready(100000));
    }
}
