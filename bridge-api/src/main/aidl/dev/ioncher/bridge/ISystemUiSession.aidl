package dev.ioncher.bridge;

import android.graphics.Rect;
import android.os.UserHandle;

interface ISystemUiSession {
    oneway void setObservationEnabled(boolean enabled);
    // One-use, short-lived geometry, submitted off the UI thread before LauncherApps.
    boolean prepareLaunch(String component, in UserHandle user, in Rect icon, long uptime);
    oneway void cancelLaunch(long uptime);
    oneway void setHomeTargets(in String[] components, in Rect[] icons);
    oneway void showOverview();
}
