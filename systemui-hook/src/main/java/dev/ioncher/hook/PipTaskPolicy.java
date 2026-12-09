package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

/** Gesture intent and a collected transition are different PiP decisions. */
final class PipTaskPolicy {
    private static final int SUPPORTS_PICTURE_IN_PICTURE = 0x400000;
    static boolean platformHome(Context context, ActivityManager.RunningTaskInfo task) {
        if (task == null || task.topActivity == null) return true;
        try {
            Object window = PrivateAccess.get(PrivateAccess.get(task, "configuration"), "windowConfiguration");
            if (!isFullscreenWindowingMode((Integer) window.getClass()
                    .getMethod("getWindowingMode").invoke(window))) return true;
            Object metadata = PrivateAccess.get(task, "topActivityInfo");
            ActivityInfo info = metadata instanceof ActivityInfo
                ? (ActivityInfo) metadata : context.getPackageManager().getActivityInfo(task.topActivity, 0);
            if (!supports(info)) return false;
            // AOSP Task.fillTaskInfo supplies null when the activity's PiP args are empty.
            // Keep any configured args (including legacy/manual user-leave PiP) with Shell.
            // Do not test only autoEnterEnabled: legacy players can enter PiP on HOME too.
            return PrivateAccess.get(task, "pictureInPictureParams") != null;
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException |
                 RuntimeException unavailable) {
            // Unknown OEM contracts must not take ownership of a potential PiP transition.
            return true;
        }
    }
    // At transition admission WMShell has already collected the resulting window mode.
    // Saved PiP args are not evidence of entry: players retain them after playback ends.
    // Do not reuse platformHome here; that conservative pre-HOME policy preserves
    // legacy onUserLeaveHint before the resulting transition is known.
    static boolean fullscreenTransition(ActivityManager.RunningTaskInfo task) {
        if (task == null) return false;
        try {
            Object window = PrivateAccess.get(PrivateAccess.get(task, "configuration"), "windowConfiguration");
            return isFullscreenWindowingMode((Integer) window.getClass()
                .getMethod("getWindowingMode").invoke(window));
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }
    static boolean supports(ActivityInfo info) { return (info.flags & SUPPORTS_PICTURE_IN_PICTURE) != 0; }
    static boolean isFullscreenWindowingMode(int mode) { return mode == 1; }
    private PipTaskPolicy() {}
}
