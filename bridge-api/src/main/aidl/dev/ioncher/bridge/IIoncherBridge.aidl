package dev.ioncher.bridge;

import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.bridge.ILauncherAnimation;
import dev.ioncher.bridge.IQuickstepInput;

// No hidden framework classes cross this boundary. Ownership requires explicit opt-in.
interface IIoncherBridge {
    int getProtocolVersion();
    int getClientCapabilities();
    ILauncherAnimation getAnimationClient();
    void attach(in ISystemUiSession session, int protocolVersion, int capabilities,
        String adapter, String fingerprint);
    void attachInput(in IQuickstepInput input);
    oneway void transitionObserved(long sequence, int type, int changeCount);
}
