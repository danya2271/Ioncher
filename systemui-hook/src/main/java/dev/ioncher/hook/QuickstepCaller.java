package dev.ioncher.hook;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import dev.ioncher.bridge.Protocol;

/** Resolve configuration/privilege at admission; touch samples authenticate the cached UID. */
final class QuickstepCaller {
    static int resolveUid(Context context) throws PackageManager.NameNotFoundException {
        int resource = context.getResources().getIdentifier(
            "config_recentsComponentName", "string", "android");
        ComponentName configured = resource == 0 ? null :
            ComponentName.unflattenFromString(context.getString(resource));
        PackageManager packages = context.getPackageManager();
        ApplicationInfo installed = packages.getApplicationInfo(Protocol.QUICKSTEP_PACKAGE, 0);
        if (configured == null || !Protocol.QUICKSTEP_PACKAGE.equals(configured.getPackageName()) ||
            (installed.flags & ApplicationInfo.FLAG_SYSTEM) == 0 ||
            packages.checkPermission("android.permission.MONITOR_INPUT", Protocol.QUICKSTEP_PACKAGE) !=
                PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Configured privileged system Quickstep required");
        return installed.uid;
    }

    static void authenticate(int expectedUid, int callingUid) {
        if (expectedUid < 0 || callingUid != expectedUid)
            throw new SecurityException("Configured privileged system Quickstep required");
    }

    private QuickstepCaller() {}
}
