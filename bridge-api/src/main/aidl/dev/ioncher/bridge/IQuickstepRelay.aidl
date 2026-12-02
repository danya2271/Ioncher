package dev.ioncher.bridge;

import dev.ioncher.bridge.IQuickstepInput;

interface IQuickstepRelay {
    int getProtocolVersion();
    IQuickstepInput getInputSession();
}
