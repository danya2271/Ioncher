package dev.ioncher.hook;

import java.util.HashSet;
import java.util.List;

/** Retain task order briefly so a left gesture can undo a right gesture after MRU changes. */
final class QuickSwitchOrder {
    private List<Integer> order = List.of();
    private int current = -1;
    private long lastLaunch;
    int select(List<Integer> recent, int foreground, int direction, long now) {
        if (recent.size() > 32 || new HashSet<>(recent).size() != recent.size() ||
            recent.stream().anyMatch(id -> id < 0) || (direction != -1 && direction != 1) || now < 0)
            throw new IllegalArgumentException("Invalid task switch catalogue");
        if (current != foreground || now < lastLaunch || now - lastLaunch > 5000 || !order.contains(foreground)) {
            order = List.copyOf(recent); current = foreground;
        }
        int index = order.indexOf(foreground);
        if (index < 0) return -1;
        for (int next = index + direction; next >= 0 && next < order.size(); next += direction)
            if (recent.contains(order.get(next))) return order.get(next);
        return -1;
    }
    void launched(int id, long now) { current = id; lastLaunch = now; }
    void clear() { order = List.of(); current = -1; lastLaunch = 0; }
}
