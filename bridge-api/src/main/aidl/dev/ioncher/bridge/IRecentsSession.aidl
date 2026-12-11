package dev.ioncher.bridge;

import android.graphics.RectF;
import dev.ioncher.bridge.IFrameCommit;

// Commands are authenticated again in SystemUI. The session owns completion.
interface IRecentsSession {
    // Both fractions are zero outside RECENTS. overviewTravel drives the wallpaper
    // during settlement; overviewBlend releases the live task and blur after a draw.
    oneway void frame(long id, in int[] taskIds, in RectF[] bounds, in float[] alpha,
        in float[] cornerRadius, float depth, int destination, float overviewTravel,
        float overviewBlend, in IFrameCommit committed);
    oneway void finish(long id, boolean toHome);
    oneway void launchTask(long id, int taskId);
    // The settled overview has rendered; release live tasks and keep the same catalogue visible.
    oneway void overviewSettled(long id);
}
