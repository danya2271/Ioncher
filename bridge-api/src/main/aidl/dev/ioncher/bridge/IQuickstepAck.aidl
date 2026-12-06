package dev.ioncher.bridge;

/** Authenticated acknowledgement of an actual input-channel operation. */
oneway interface IQuickstepAck {
    void completed(long generation, boolean success);
}
