package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

/** PiP tasks retain platform HOME, transition and user-leave behavior. No leash adoption. */
final class PipTaskPolicy {
    private static final int SUPPORTS_PICTURE_IN_PICTURE = 0x400000;
    static boolean platformHome(Context context, ActivityManager.RunningTaskInfo task) {
        if (task == null || task.topActivity == null) return true;
        try {
            ActivityInfo info = context.getPackageManager().getActivityInfo(task.topActivity, 0);
            return supports(info);
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return true;
        }
    }
    static boolean supports(ActivityInfo info) { return (info.flags & SUPPORTS_PICTURE_IN_PICTURE) != 0; }
    /** Call after fullscreen validation: entering apps animate; PiP exits retain Shell's path. */
    static boolean retainFullscreenForPlatform(boolean declaresPip, boolean opening) {
        return !opening && declaresPip;
    }
    private PipTaskPolicy() {}
}
