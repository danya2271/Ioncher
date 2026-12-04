package dev.ioncher.bridge;

import android.graphics.RectF;
import dev.ioncher.bridge.IFrameCommit;

interface ITransitionFinish {
    oneway void frame(long sessionId, in RectF bounds, float alpha, float depth,
        float cornerRadius, in IFrameCommit committed);
    oneway void finish(long sessionId);
}
