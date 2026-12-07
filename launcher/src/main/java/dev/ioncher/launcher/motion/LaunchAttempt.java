package dev.ioncher.launcher.motion;

import java.util.concurrent.atomic.AtomicInteger;

/** One attempt: ordinary launch/deadline and Shell resume are mutually exclusive. */
public final class LaunchAttempt {
    private final AtomicInteger state = new AtomicInteger();
    public boolean pending() { return state.get() == 0; }
    public boolean dispatch() { return state.compareAndSet(0, 1); }
    public boolean claimResume() { return state.compareAndSet(0, 2); }
    public boolean resumeHandled() { return state.get() >= 2; }
    public boolean abortResume() { return state.compareAndSet(2, 3); }
}
