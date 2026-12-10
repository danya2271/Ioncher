package dev.ioncher.bridge;

import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.bridge.ILauncherAnimation;
import dev.ioncher.bridge.IQuickstepInput;
import dev.ioncher.bridge.IQuickstepControl;

// No hidden framework classes cross this boundary. Ownership requires explicit opt-in.
interface IIoncherBridge {
    int getProtocolVersion();
    int getClientCapabilities();
    ILauncherAnimation getAnimationClient();
    void attach(in ISystemUiSession session, int protocolVersion, int capabilities,
        String adapter, String fingerprint);
    void attachInput(in IQuickstepInput input);
    IQuickstepControl getQuickstepControl();
    void setInputProviderState(boolean active, long uptime);
    oneway void transitionObserved(long sequence, int type, int changeCount);
    // Initial profile, fetched once before the hook admits custom transitions.
    long[] getAnimationSettings();
}
