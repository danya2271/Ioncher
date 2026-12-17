package dev.ioncher.bridge;

import android.graphics.Rect;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.os.UserHandle;
import dev.ioncher.bridge.ILaunchClaim;

interface ISystemUiSession {
    oneway void setObservationEnabled(boolean enabled);
    // One-use, short-lived geometry, submitted off the UI thread before LauncherApps.
    boolean prepareLaunch(String component, in UserHandle user, in Rect icon, long uptime);
    // Returns only platform-generated launch options, or null for the ordinary launcher path.
    Bundle prepareShortcutLaunch(String packageName, String tileKey, in UserHandle user, in Rect icon, long uptime);
    oneway void cancelLaunch(long uptime);
    oneway void setHomeTargets(in String[] components, in Rect[] icons);
    oneway void showOverview();
    // Resume the still-owned task by reversing its HOME trajectory; false keeps normal launch.
    boolean resumeReturningApp(String component, in UserHandle user, long uptime, in ILaunchClaim claim);
    // Bounded icon artwork, published off the frame path; not an application screenshot.
    oneway void setHomeIconArtwork(String component, in Bitmap artwork);
    // Fixed-size profile update from the authenticated launcher, never on the frame path.
    oneway void setAnimationSettings(long revision, int openingZoom, int closingZoom, int blur, int speed);
    // Only visible primary-user app tiles, in untransformed HOME screen coordinates.
    oneway void setHomeTapTargets(in String[] components, in Rect[] tiles);
}
