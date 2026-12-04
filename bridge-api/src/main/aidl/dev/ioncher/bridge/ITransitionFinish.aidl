package dev.ioncher.bridge;

interface ITransitionFinish {
    oneway void frame(long sessionId, float progress, float cornerRadius);
    oneway void finish(long sessionId);
}
