package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Confined to HomeTransitionController's lock. A package alone never identifies an action. */
final class ShortcutOrigins {
    private record Request(String pkg, String key, IBinder cookie, long time) {}
    private final LinkedHashMap<Long, Request> requests = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Request> launched = new LinkedHashMap<>();

    Bundle prepare(String pkg, String key, long time) {
        try {
            Binder cookie = new Binder();
            ActivityOptions options = ActivityOptions.makeBasic();
            ActivityOptions.class.getMethod("setLaunchCookie", IBinder.class).invoke(options, cookie);
            Bundle result = options.toBundle();
            return record(pkg, key, cookie, time) ? result : null;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }
    boolean record(String pkg, String key, IBinder cookie, long time) {
        requests.values().removeIf(request -> time - request.time() > 1500);
        if (requests.size() >= 8 || requests.containsKey(time)) return false;
        requests.put(time, new Request(pkg, key, cookie, time));
        return true;
    }
    private static boolean matches(Request request, ActivityManager.RunningTaskInfo task) {
        if (task.taskId < 0 || task.baseActivity == null || !request.pkg().equals(task.baseActivity.getPackageName())) return false;
        try {
            return (Integer) PrivateAccess.get(task, "userId") == 0 && (Integer) PrivateAccess.get(task, "displayId") == 0 &&
                PrivateAccess.get(task, "launchCookies") instanceof List<?> cookies && cookies.size() <= 64 &&
                cookies.contains(request.cookie());
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }
    String opening(ActivityManager.RunningTaskInfo task, long now) {
        requests.values().removeIf(request -> now - request.time() > 1500);
        Request found = null;
        for (Request request : requests.values()) if (matches(request, task)) {
            if (found != null) return null;
            found = request;
        }
        if (found == null) return null;
        requests.remove(found.time());
        launched.put(task.taskId, found);
        while (launched.size() > 128) launched.remove(launched.keySet().iterator().next());
        return found.key();
    }
    String returning(ActivityManager.RunningTaskInfo task, String fallback) {
        Request request = launched.get(task.taskId);
        if (request == null) return fallback;
        if (matches(request, task)) return request.key();
        launched.remove(task.taskId);
        return fallback;
    }
    void normalLaunch(int taskId) { launched.remove(taskId); }
    void cancel(long time) { requests.remove(time); }
    void retain(Set<String> visible) {
        requests.values().removeIf(request -> !visible.contains(request.key()));
        launched.values().removeIf(request -> !visible.contains(request.key()));
    }
    void clear() { requests.clear(); launched.clear(); }
}
