package dev.ioncher.bridge;

import dev.ioncher.bridge.IQuickstepInput;
import dev.ioncher.bridge.IQuickstepControl;

interface IQuickstepRelay {
    int getProtocolVersion();
    IQuickstepInput getInputSession();
    void attachControl(in IQuickstepControl control);
}
