package dev.ioncher.hook;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.LongSupplier;

/** Worker-confined task switching; focus acknowledgement precedes the next spatial step. */
final class QuickSwitchController {
    interface Tasks {
        boolean allowed();
        List<Integer> recent() throws ReflectiveOperationException;
        int foreground();
        boolean launch(int task, int direction) throws ReflectiveOperationException;
    }
    interface Scheduler { void later(Runnable action, long delay); }
    private final Tasks tasks;
    private final Scheduler scheduler;
    private final LongSupplier clock;
    private final QuickSwitchOrder order = new QuickSwitchOrder();
    private final ArrayDeque<Integer> queue = new ArrayDeque<>();
    private int target = -1, source = -1;
    private long deadline, generation;
    QuickSwitchController(Tasks tasks, Scheduler scheduler, LongSupplier clock) {
        this.tasks = tasks; this.scheduler = scheduler; this.clock = clock;
    }
    void request(int direction) {
        if (direction != -1 && direction != 1) throw new IllegalArgumentException("Invalid switch direction");
        if (!tasks.allowed() || queue.size() >= 8) return;
        queue.addLast(direction);
        if (target < 0) next();
    }
    void reset() {
        generation++; queue.clear(); target = source = -1; order.clear();
    }
    private void next() {
        if (!tasks.allowed()) { reset(); return; }
        while (!queue.isEmpty()) {
            int direction = queue.removeFirst();
            try {
                int foreground = tasks.foreground();
                int selected = order.select(tasks.recent(), foreground, direction, clock.getAsLong());
                if (selected < 0) continue;
                if (!tasks.allowed() || tasks.foreground() != foreground || !tasks.launch(selected, direction)) {
                    reset(); return;
                }
                source = foreground; target = selected;
                deadline = clock.getAsLong() + 1000;
                await(++generation);
                return;
            } catch (ReflectiveOperationException | RuntimeException error) {
                reset();
                throw new IllegalStateException("Task switch failed", error);
            }
        }
    }
    private void await(long token) {
        if (token != generation || target < 0) return;
        try {
            int foreground = tasks.foreground();
            if (!tasks.allowed()) { reset(); return; }
            if (foreground == target) {
                order.launched(target, clock.getAsLong()); target = source = -1; next();
            } else if ((foreground != source && foreground >= 0) || clock.getAsLong() >= deadline) reset();
            else scheduler.later(() -> await(token), 16);
        } catch (RuntimeException error) {
            reset();
            throw error;
        }
    }
}
