package dev.ioncher.bridge;

import dev.ioncher.bridge.IQuickstepAck;

/** Called by platform-signed SystemUI only, not by the launcher that relays this capability. */
oneway interface IQuickstepControl {
    void suspendInput(long generation, IBinder lifetime, in IQuickstepAck reply);
    void resumeInput(long generation, in IQuickstepAck reply);
}
