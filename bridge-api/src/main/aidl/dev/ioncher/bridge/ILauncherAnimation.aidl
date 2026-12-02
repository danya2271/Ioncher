package dev.ioncher.bridge;

import android.view.SurfaceControl;
import android.graphics.Rect;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.bridge.IRecentsSession;
import android.os.Bundle;

interface ILauncherAnimation {
    oneway void overviewInput(long id, int action, float x, float y, long downTime, long eventTime);
    oneway void animateHome(long sessionId, in SurfaceControl leash, in Rect source,
        String packageName, in ITransitionFinish finish);
    oneway void cancel(long sessionId);
    oneway void recentsStarted(long sessionId, in Bundle[] tasks, in IRecentsSession session);
    oneway void gestureProgress(long sessionId, float progress, int destination);
    oneway void recentsEnded(long sessionId, boolean cancelled);
}
