package dev.ioncher.hook;

/** Resolve launcher aliases before joining a live task, without matching a same-package task. */
final class LaunchIdentity {
    static boolean matches(String requested, String targetActivity, java.util.List<String> liveTasks) {
        String canonical = canonical(requested, targetActivity);
        if (canonical == null || liveTasks == null || liveTasks.size() > 64) return false;
        for (String live : liveTasks) {
            String activity = canonical(live, null);
            if (canonical.equals(activity)) return true;
        }
        return false;
    }
    static boolean matchesTask(android.content.ComponentName request, android.app.ActivityManager.RunningTaskInfo task) {
        if (request == null || task == null || task.baseActivity == null ||
            !request.getPackageName().equals(task.baseActivity.getPackageName())) return false;
        return request.equals(task.baseActivity) || request.equals(task.topActivity) ||
            (task.baseIntent != null && request.equals(task.baseIntent.getComponent()));
    }
    private static String canonical(String component, String targetActivity) {
        if (component == null || component.length() > 512) return null;
        int separator = component.indexOf('/');
        if (separator < 1 || separator == component.length() - 1 ||
            component.indexOf('/', separator + 1) >= 0) return null;
        String pkg = component.substring(0, separator);
        String activity = targetActivity == null || targetActivity.isBlank()
            ? component.substring(separator + 1) : targetActivity;
        if (pkg.length() > 255 || activity.length() > 256 || activity.isBlank() ||
            activity.indexOf('/') >= 0) return null;
        if (activity.startsWith(".")) activity = pkg + activity;
        else if (activity.indexOf('.') < 0) activity = pkg + "." + activity;
        return pkg + "/" + activity;
    }
    private LaunchIdentity() {}
}
