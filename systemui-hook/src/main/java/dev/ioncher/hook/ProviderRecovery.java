package dev.ioncher.hook;

/** Transient connection failures retry only after rollback; unconfirmed cleanup stays blocked. */
final class ProviderRecovery {
    private long retryAt;
    private int failures;
    private boolean eligible, blocked, restoring;
    void eligibility(boolean value) {
        if (value && !eligible) { retryAt = 0; failures = 0; }
        eligible = value;
    }
    boolean ready(long now) { return eligible && !blocked && !restoring && now >= retryAt; }
    void retry(long now) {
        retryAt = now + (500L << Math.min(failures, 4));
        failures = Math.min(failures + 1, 4);
    }
    void connected() { retryAt = 0; failures = 0; }
    void restoring() { restoring = true; }
    void restored() { restoring = false; }
    void block() { blocked = true; }
}
