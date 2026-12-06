package com.android.systemui.shared.system;
public class InputChannelCompat {
    public interface InputEventListener { void onInputEvent(android.view.InputEvent event); }
    public static class InputEventReceiver { public void dispose() {} }
}
