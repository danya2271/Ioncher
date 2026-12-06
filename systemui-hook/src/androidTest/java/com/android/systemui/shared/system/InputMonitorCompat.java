package com.android.systemui.shared.system;
public class InputMonitorCompat {
    public int pilfers;
    public InputMonitorCompat() {}
    public InputMonitorCompat(String name, int display) {}
    public void pilferPointers() { pilfers++; }
    public void dispose() {}
    public InputChannelCompat.InputEventReceiver getInputReceiver(android.os.Looper looper,
            android.view.Choreographer choreographer, InputChannelCompat.InputEventListener listener) {
        return new InputChannelCompat.InputEventReceiver();
    }
}
