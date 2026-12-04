package com.android.quickstep.inputconsumers;

import android.content.Context;
import android.view.MotionEvent;
import com.android.quickstep.*;
import com.android.systemui.shared.system.*;
import java.util.ArrayList;
import java.util.function.Consumer;

/** Models the exact deferred-start contract; never included in the shipped APK. */
public class OtherActivityInputConsumer extends android.content.ContextWrapper {
    private final TaskAnimationManager mTaskAnimationManager;
    private final InputMonitorCompat mInputMonitorCompat;
    private final boolean mIsDeferredDownTarget;
    private final float mSquaredTouchSlop = 400;
    public final ArrayList<Integer> events = new ArrayList<>();
    public int starts, completions, cleanups;
    public boolean throwOnMove;
    private float x, y;
    public OtherActivityInputConsumer(Context context, RecentsAnimationDeviceState state,
        TaskAnimationManager manager, GestureState gesture, boolean deferred,
        Consumer<OtherActivityInputConsumer> completed, InputMonitorCompat monitor,
        InputChannelCompat.InputEventReceiver receiver, boolean disabled, AbsSwipeUpHandler.Factory factory) {
        super(context); mTaskAnimationManager = manager; mInputMonitorCompat = monitor;
        mIsDeferredDownTarget = deferred && !manager.isRecentsAnimationRunning();
    }
    public void onMotionEvent(MotionEvent event) {
        events.add(event.getActionMasked());
        if (event.getActionMasked() == 0) {
            x = event.getX(); y = event.getY();
            if (!mIsDeferredDownTarget) starts++;
        }
        if (event.getActionMasked() == 2) {
            if (throwOnMove) throw new IllegalStateException("Original Quickstep failure");
            float dx = event.getX() - x, dy = event.getY() - y;
            if (mIsDeferredDownTarget && starts == 0 && dx * dx + dy * dy >= mSquaredTouchSlop) starts++;
        }
    }
    public void onConsumerAboutToBeSwitched() {}
    private void onInteractionGestureFinished() { completions++; cleanupAfterGesture(); }
    private void cleanupAfterGesture() { cleanups++; }
}
