package dev.ioncher.bridge;

// Acknowledges a compositor commit, not physical display presentation.
oneway interface IFrameCommit {
    void committed(long sessionId);
}
