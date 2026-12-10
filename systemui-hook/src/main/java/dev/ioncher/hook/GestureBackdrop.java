package dev.ioncher.hook;

import dev.ioncher.bridge.NativeMotion;
import dev.ioncher.bridge.Protocol;

/** Android adapter for the native blur envelope. No native handles or per-frame allocations. */
final class GestureBackdrop {
    private final double[] state = {0, 0, 0, -1, 1};
    float frame(int destination, float depth, float size, float icon) {
        return frame(destination, depth, size, icon, false);
    }
    float frame(int destination, float depth, float size, float icon, boolean joined) {
        NativeMotion.backdropFrame(state, destination, depth, size, icon, false, false, joined);
        return (float) state[0];
    }
    float window(boolean opening, float depth, float size, float icon) {
        NativeMotion.backdropFrame(state, opening ? Protocol.GESTURE_CANCEL : Protocol.GESTURE_HOME,
            depth, size, icon, true, opening, true);
        return (float) state[0];
    }
    void inherit(GestureBackdrop previous) {
        if (previous.initialized()) System.arraycopy(previous.state, 0, state, 0, state.length);
    }
    void clear() { state[0]=state[1]=state[2]=0; state[3]=-1; state[4]=1; }
    boolean initialized() { return state[3] >= 0; }
    float strength() { return (float) state[0]; }
    int layer() { return (int) state[4]; }
}
