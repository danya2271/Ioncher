package dev.ioncher.bridge;

import android.view.SurfaceControl;
import android.graphics.Rect;
import dev.ioncher.bridge.ITransitionFinish;

interface ILauncherAnimation {
    oneway void animateHome(long sessionId, in SurfaceControl leash, in Rect source,
        String packageName, in ITransitionFinish finish);
    oneway void cancel(long sessionId);
}
