package dev.ioncher.bridge;

import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.bridge.ILauncherAnimation;

// No hidden framework classes cross this boundary. Ownership requires explicit opt-in.
interface IIoncherBridge {
    int getProtocolVersion();
    int getClientCapabilities();
    ILauncherAnimation getAnimationClient();
    void attach(in ISystemUiSession session, int protocolVersion, int capabilities,
        String adapter, String fingerprint);
    oneway void transitionObserved(long sequence, int type, int changeCount);
}
