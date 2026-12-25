package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.Context;
import java.util.List;

/** A pinned overlay may precede the focused fullscreen app in getRunningTasks. */
final class ForegroundTasks {
    private static final int LIMIT = 32;
    static ActivityManager.RunningTaskInfo current(Context context) {
        try {
            return select(context.getSystemService(ActivityManager.class).getRunningTasks(LIMIT));
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }
    static ActivityManager.RunningTaskInfo select(List<ActivityManager.RunningTaskInfo> tasks)
            throws ReflectiveOperationException {
        if (tasks == null || tasks.size() > LIMIT) return null;
        ActivityManager.RunningTaskInfo first = null;
        for (var task : tasks) {
            if (task == null || task.topActivity == null ||
                (Integer) PrivateAccess.get(task, "userId") != 0 ||
                (Integer) PrivateAccess.get(task, "displayId") != 0) continue;
            Object window = PrivateAccess.get(PrivateAccess.get(task, "configuration"), "windowConfiguration");
            int mode = (Integer) window.getClass().getMethod("getWindowingMode").invoke(window);
            int type = (Integer) window.getClass().getMethod("getActivityType").invoke(window);
            if (mode == 2) continue; // PiP is an overlay, never the horizontal/vertical gesture owner.
            if ((Boolean) PrivateAccess.get(task, "isFocused")) return mode == 1 && (type == 1 || type == 2) ? task : null;
            if (first == null && mode == 1 && (type == 1 || type == 2) &&
                (Boolean) PrivateAccess.get(task, "isVisible")) first = task;
        }
        // getRunningTasks is capped, not an all-or-nothing inventory. An explicitly
        // focused owner above is authoritative even when older tasks were omitted.
        // Never guess from visibility alone if the focused task may be outside the page.
        return tasks.size() == LIMIT ? null : first;
    }
    static boolean isHome(ActivityManager.RunningTaskInfo task) {
        return task != null && task.topActivity != null &&
            dev.ioncher.bridge.Protocol.LAUNCHER_PACKAGE.equals(task.topActivity.getPackageName());
    }
    private ForegroundTasks() {}
}
