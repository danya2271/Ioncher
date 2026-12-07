package dev.ioncher.hook;

import dev.ioncher.bridge.TransitionLease;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

/** Shell-executor confined barrier. Early visual completion must not finish the playing root. */
final class WindowTransitionGroup<T> {
    private final List<T> members = new ArrayList<>();
    private final Set<T> done = new HashSet<>();
    private final BiConsumer<T, TransitionLease.Reason> release;
    private final BiConsumer<T, TransitionLease.Reason> cancel;
    private boolean closed, released;
    private TransitionLease.Reason failure;
    WindowTransitionGroup(BiConsumer<T, TransitionLease.Reason> release,
                          BiConsumer<T, TransitionLease.Reason> cancel) {
        this.release = release; this.cancel = cancel;
    }
    boolean add(T member) {
        if (closed || members.size() >= 8 || members.contains(member)) return false;
        members.add(member); return true;
    }
    boolean closed() { return closed; }
    List<T> members() { return List.copyOf(members); }
    void closeAdmission() { closed = true; }
    boolean retire(T member) {
        // The playing root must survive until Shell receives its one finish callback.
        if (closed || released || members.isEmpty() || members.get(0).equals(member) || !done.contains(member))
            return false;
        members.remove(member); done.remove(member);
        release.accept(member, TransitionLease.Reason.FINISHED);
        return true;
    }
    void abort(TransitionLease.Reason reason) {
        closed = true;
        for (T member : List.copyOf(members))
            if (!done.contains(member)) cancel.accept(member, reason);
    }
    void finish(T member, TransitionLease.Reason reason) {
        if (released || !members.contains(member) || !done.add(member)) return;
        if (reason != TransitionLease.Reason.FINISHED && failure == null) {
            failure = reason; closed = true;
            for (T other : List.copyOf(members))
                if (!done.contains(other)) cancel.accept(other, reason);
        }
        // Cancellation may re-enter synchronously: release state before any external callback.
        if (released || done.size() != members.size()) return;
        released = closed = true;
        List<T> cleanup = List.copyOf(members);
        TransitionLease.Reason result = failure == null ? TransitionLease.Reason.FINISHED : failure;
        // Merged children first, playing root last. Child merge callbacks are already acknowledged.
        for (int i = cleanup.size() - 1; i >= 0; --i) release.accept(cleanup.get(i), result);
    }
}
