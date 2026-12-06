package com.android.systemui.shared.system;
public class InputConsumerController {
    public interface InputListener { boolean onInputEvent(android.view.InputEvent event); }
    private boolean registered = true;
    public static InputConsumerController getRecentsAnimationInputConsumer() { return new InputConsumerController(); }
    public void registerInputConsumer() { registered = true; }
    public void unregisterInputConsumer() { registered = false; }
    public boolean isRegistered() { return registered; }
    public void setInputListener(InputListener listener) {}
    public static class InputEventReceiver { public void onInputEvent(android.view.InputEvent event) {} }
}
