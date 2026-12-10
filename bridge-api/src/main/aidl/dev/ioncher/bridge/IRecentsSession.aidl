package dev.ioncher.bridge;

import android.graphics.RectF;
import dev.ioncher.bridge.IFrameCommit;

// Commands are authenticated again in SystemUI. The session owns completion.
interface IRecentsSession {
    oneway void frame(long id, in int[] taskIds, in RectF[] bounds, in float[] alpha,
        in float[] cornerRadius, float depth, int destination, in IFrameCommit committed);
    oneway void finish(long id, boolean toHome);
    oneway void launchTask(long id, int taskId);
    // The settled overview has rendered; release live tasks and keep the same catalogue visible.
    oneway void overviewSettled(long id);
}
