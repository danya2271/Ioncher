package dev.ioncher.hook;

import android.app.ActivityManager;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

/** PiP capability, auto-entry, and the resulting window mode are separate decisions. */
final class PipTaskPolicy {
    private static final int SUPPORTS_PICTURE_IN_PICTURE = 0x400000;
    // Do not join a potentially PiP-capable opening into a running recents close.
    static boolean avoidLaunchJoin(Context context, ActivityManager.RunningTaskInfo task) {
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
            // Keep a configured opening on its own transition, including legacy players.
            return PrivateAccess.get(task, "pictureInPictureParams") != null;
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException |
                 RuntimeException unavailable) {
            // Unknown OEM contracts must not take ownership of a potential PiP transition.
            return true;
        }
    }
    // Match Quickstep's auto-entry signal on the collected closing target. Aspect ratio,
    // source hint and other saved params alone cannot distinguish playback from browsing.
    // Ordinary HOME still sends user-leave: a legacy player may decide to enter PiP then.
    static boolean autoEnterOnHome(Object target, ActivityManager.RunningTaskInfo task) {
        if (target == null || task == null) return false;
        try {
            return Boolean.TRUE.equals(PrivateAccess.get(target, "allowEnterPip")) &&
                PrivateAccess.get(task, "pictureInPictureParams") instanceof PictureInPictureParams params &&
                params.isAutoEnterEnabled();
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // Keep the normal animation and let Android make the final PiP decision.
            return false;
        }
    }
    // At transition admission WMShell has already collected the resulting window mode.
    // Saved PiP args are not evidence of entry: players retain them after playback ends.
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
