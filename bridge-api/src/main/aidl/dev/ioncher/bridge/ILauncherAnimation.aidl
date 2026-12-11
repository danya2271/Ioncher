package dev.ioncher.bridge;

import android.view.SurfaceControl;
import android.graphics.Rect;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.bridge.IRecentsSession;
import android.os.Bundle;
import dev.ioncher.bridge.IHistorySession;
import dev.ioncher.bridge.IHomeIconsReady;

interface ILauncherAnimation {
    oneway void overviewInput(long id, int action, float x, float y, long downTime, long eventTime);
    oneway void animateWindow(long sessionId, in SurfaceControl leash, in Rect source,
        in Rect icon, String packageName, int taskId, boolean opening, in ITransitionFinish finish,
        in double[] initialMotion);
    oneway void cancel(long sessionId);
    oneway void recentsStarted(long sessionId, in Bundle[] tasks, in IRecentsSession session);
    oneway void gestureProgress(long sessionId, float progress, int destination,
        float velocity, float horizontal);
    oneway void recentsEnded(long sessionId, boolean cancelled);
    oneway void historyStarted(long sessionId, long replacingRecentsId, in Bundle[] tasks, in IHistorySession session);
    oneway void historyProgress(long sessionId, float progress, int destination);
    oneway void historyTaskRemoved(long sessionId, int taskId);
    oneway void historyEnded(long sessionId);
    oneway void retargetWindow(long sessionId, boolean opening);
    oneway void recentsTakeover(long sessionId, in Bundle[] poses, float progress,
        int destination, float velocity, float horizontal);
    // Metadata/sanitized snapshots are separate from the live transition capabilities.
    oneway void recentsCatalogue(long sessionId, in Bundle[] tasks, in IHistorySession session);
    oneway void recentsTaskRemoved(long sessionId, int taskId);
    oneway void recentsDepth(long sessionId, float depth, boolean joinedWindows);
    oneway void windowMotionState(long sessionId, boolean active);
    // Empty packages releases namespace/id; ready acknowledges the resulting HOME frame.
    oneway void homeIconState(long id, boolean recents, in String[] packages, in IHomeIconsReady ready);
    // Confirmed single-finger tap on a published workspace/dock tile during live HOME.
    oneway void homeTap(long id, String component, float x, float y, long eventTime);
}
