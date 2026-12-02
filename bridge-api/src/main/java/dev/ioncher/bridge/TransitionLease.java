package dev.ioncher.bridge;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Exactly-once completion gate shared by the experimental SystemUI HOME adapter.
 * Shell executor must remain live. Watchdog scheduling belongs to the adapter.
 */
public final class TransitionLease {
    public enum Reason { FINISHED, CANCELLED, CLIENT_DIED, TIMEOUT, CONSUMED }
    private final AtomicBoolean done = new AtomicBoolean();
    private final Executor shellExecutor;
    private final Consumer<Reason> completion;
    public TransitionLease(Executor shellExecutor, Consumer<Reason> completion) {
        this.shellExecutor = java.util.Objects.requireNonNull(shellExecutor);
        this.completion = java.util.Objects.requireNonNull(completion);
    }
    public boolean finish(Reason reason) {
        java.util.Objects.requireNonNull(reason);
        if (!done.compareAndSet(false, true)) return false;
        shellExecutor.execute(() -> completion.accept(reason));
        return true;
    }
    public boolean isDone() { return done.get(); }
}
