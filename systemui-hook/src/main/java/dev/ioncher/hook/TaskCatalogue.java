package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.Paint;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.ThumbnailSpec;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Worker-only private task APIs. Catalogue entries never contain surface/buffer handles. */
final class TaskCatalogue {
    static final int LIMIT = 32;
    record Task(int id, String app, Rect bounds, String title) {
        Bundle bundle() {
            Bundle value = new Bundle();
            value.putInt("taskId", id); value.putString("package", app);
            value.putParcelable("bounds", new Rect(bounds)); value.putString("title", title);
            return value;
        }
    }
    private final Context context;
    private final Object service;
    private final Method recent, list, launch, remove, snapshot;
    private final boolean snapshotCanCapture;
    TaskCatalogue(Context context) throws ReflectiveOperationException {
        this.context = context;
        Class<?> atm = Class.forName("android.app.ActivityTaskManager");
        service = atm.getMethod("getService").invoke(null);
        Class<?> type = Class.forName("android.app.IActivityTaskManager");
        recent = type.getMethod("getRecentTasks", int.class, int.class, int.class);
        list = Class.forName("android.content.pm.ParceledListSlice").getMethod("getList");
        launch = type.getMethod("startActivityFromRecents", int.class, Bundle.class);
        remove = type.getMethod("removeTask", int.class);
        Method candidate;
        boolean canCapture;
        try { candidate = type.getMethod("getTaskSnapshot", int.class, boolean.class, boolean.class); canCapture = true; }
        catch (NoSuchMethodException modern) {
            candidate = type.getMethod("getTaskSnapshot", int.class, boolean.class); canCapture = false;
        }
        snapshot = candidate; snapshotCanCapture = canCapture;
    }
    List<Task> load() throws ReflectiveOperationException {
        Object result = recent.invoke(service, LIMIT, 0, 0);
        Object values = list.invoke(result);
        if (!(values instanceof List<?> tasks) || tasks.size() > LIMIT)
            throw new IllegalStateException("Unbounded task catalogue");
        List<Task> accepted = new ArrayList<>();
        HashSet<Integer> ids = new HashSet<>();
        for (Object value : tasks) {
            if (!(value instanceof ActivityManager.RecentTaskInfo info) || info.taskId < 0 ||
                (Integer) PrivateAccess.get(info, "userId") != 0 ||
                info.baseActivity == null || info.baseIntent == null ||
                (info.baseIntent.getFlags() & Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0) continue;
            String app = info.baseActivity.getPackageName();
            if (Protocol.LAUNCHER_PACKAGE.equals(app) || Protocol.QUICKSTEP_PACKAGE.equals(app)) continue;
            Object configuration = PrivateAccess.get(info, "configuration");
            Object window = PrivateAccess.get(configuration, "windowConfiguration");
            if ((Integer) window.getClass().getMethod("getActivityType").invoke(window) != 1 ||
                (Integer) window.getClass().getMethod("getWindowingMode").invoke(window) != 1 ||
                (Integer) PrivateAccess.get(info, "displayId") != 0) continue;
            Rect bounds = (Rect) window.getClass().getMethod("getBounds").invoke(window);
            if (bounds == null || bounds.isEmpty() || bounds.width() > 16384 || bounds.height() > 16384 ||
                !ids.add(info.taskId)) continue;
            CharSequence label = info.taskDescription == null ? null : info.taskDescription.getLabel();
            String title = label == null ? app : label.toString();
            if (title.length() > 160) title = title.substring(0, 160);
            accepted.add(new Task(info.taskId, app, new Rect(bounds), title));
        }
        return List.copyOf(accepted);
    }
    boolean homeOnTop() {
        var tasks = context.getSystemService(ActivityManager.class).getRunningTasks(1);
        return !tasks.isEmpty() && tasks.get(0).topActivity != null &&
            Protocol.LAUNCHER_PACKAGE.equals(tasks.get(0).topActivity.getPackageName());
    }
    int foregroundTask() {
        var tasks = context.getSystemService(ActivityManager.class).getRunningTasks(1);
        return tasks.isEmpty() ? -1 : tasks.get(0).taskId;
    }
    boolean launch(int id) throws ReflectiveOperationException {
        return (Integer) launch.invoke(service, id, ActivityOptions.makeBasic().toBundle()) >= 0;
    }
    boolean switchTask(int id, int direction) throws ReflectiveOperationException {
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("Invalid switch direction");
        try {
            Context resources = context.createPackageContext("dev.ioncher.hook", 0);
            // Finger right reveals the older task on the left. The current window follows
            // the finger right; the selected older window enters from the left.
            ActivityOptions options = ActivityOptions.makeCustomAnimation(resources,
                direction > 0 ? R.anim.switch_enter_left : R.anim.switch_enter_right,
                direction > 0 ? R.anim.switch_exit_right : R.anim.switch_exit_left);
            return (Integer) launch.invoke(service, id, options.toBundle()) >= 0;
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return launch(id); // Test harness/removed hook: ordinary platform launch remains.
        }
    }
    boolean remove(int id) throws ReflectiveOperationException { return (Boolean) remove.invoke(service, id); }
    Bitmap thumbnail(int id) throws ReflectiveOperationException {
        Object task = snapshotCanCapture ? snapshot.invoke(service, id, false, false) : snapshot.invoke(service, id, false);
        if (task == null) return null;
        HardwareBuffer buffer = (HardwareBuffer) task.getClass().getMethod("getHardwareBuffer").invoke(task);
        if (buffer == null) return null;
        Bitmap hardware = null;
        try (buffer) {
            // Respect platform-sanitized snapshots, including app-theme snapshots. Never read
            // protected buffers or request a fresh capture of a secure/hidden application.
            if (buffer.isClosed() || (buffer.getUsage() & HardwareBuffer.USAGE_PROTECTED_CONTENT) != 0 ||
                buffer.getWidth() > 4096 || buffer.getHeight() > 4096 ||
                (long) buffer.getWidth() * buffer.getHeight() > 8_388_608) return null;
            ColorSpace color = (ColorSpace) task.getClass().getMethod("getColorSpace").invoke(task);
            hardware = Bitmap.wrapHardwareBuffer(buffer, color);
            if (hardware == null) return null;
            Rect display = context.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
            double ratio = ThumbnailSpec.scale(hardware.getWidth(), hardware.getHeight(),
                Math.max(1, Math.round(display.width() * .76f)), Math.max(1, Math.round(display.height() * .68f)));
            int width = Math.max(1, (int) (hardware.getWidth() * ratio));
            int height = Math.max(1, (int) (hardware.getHeight() * ratio));
            // Software Canvas needs a software copy. Binder carries an immutable shared-memory
            // bitmap rather than megabytes of inline pixels.
            Bitmap software = hardware.copy(Bitmap.Config.ARGB_8888, false);
            if (software == null) return null;
            try {
                Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                try {
                    new Canvas(output).drawBitmap(software, null, new Rect(0, 0, width, height),
                        new Paint(Paint.FILTER_BITMAP_FLAG));
                    return output.asShared();
                } finally { output.recycle(); }
            } finally { software.recycle(); }
        } finally { if (hardware != null) hardware.recycle(); }
    }
}
