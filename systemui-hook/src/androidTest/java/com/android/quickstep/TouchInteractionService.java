package com.android.quickstep;
public class TouchInteractionService extends android.app.Service {
    public com.android.systemui.shared.system.InputMonitorCompat mInputMonitorCompat =
        new com.android.systemui.shared.system.InputMonitorCompat();
    public com.android.systemui.shared.system.InputChannelCompat.InputEventReceiver mInputEventReceiver =
        new com.android.systemui.shared.system.InputChannelCompat.InputEventReceiver();
    public com.android.systemui.shared.system.InputConsumerController mInputConsumer =
        new com.android.systemui.shared.system.InputConsumerController();
    public TaskAnimationManager mTaskAnimationManager = new TaskAnimationManager();
    public Object mInputMonitorDisplayModel;
    public boolean failDisposal;
    public int inputs;
    public void onInputEvent(android.view.InputEvent event) { inputs++; }
    private void disposeEventHandlers(String reason) {
        if (failDisposal) throw new IllegalStateException("Deliberate disposal failure");
        mInputEventReceiver.dispose(); mInputEventReceiver = null;
        mInputMonitorCompat.dispose(); mInputMonitorCompat = null;
    }
    private void initInputMonitor(String reason) {
        mInputMonitorCompat = new com.android.systemui.shared.system.InputMonitorCompat();
        mInputEventReceiver = new com.android.systemui.shared.system.InputChannelCompat.InputEventReceiver();
    }
    @Override public android.os.IBinder onBind(android.content.Intent intent) { return null; }
}
