package dev.ioncher.launcher;

import android.content.Intent;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.motion.NativeSpring;
import dev.ioncher.bridge.IIoncherBridge;
import dev.ioncher.launcher.ui.DrawerGestureLayout;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.widget.FrameLayout;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LauncherSmokeTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);

    @Test public void homeAndNativeLibraryStart() {
        assertFalse(activity.getActivity().isFinishing());
        assertTrue(activity.getActivity().getWindow().getDecorView().isAttachedToWindow());
    }
    @Test public void nativeSpringCompletesOnChoreographer() throws Exception {
        var done = new CountDownLatch(1);
        var spring = new AtomicReference<NativeSpring>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            var animation = new NativeSpring(value -> {
                if (value == 1f) done.countDown();
                return kotlin.Unit.INSTANCE;
            });
            spring.set(animation);
            animation.animateTo(1f);
        });
        assertTrue("Native spring did not finish", done.await(3, TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> spring.get().close());
    }
    @Test public void upwardDragOpensLibrary() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var root = new AtomicReference<DrawerGestureLayout>();
        instrumentation.runOnMainSync(() -> {
            var content = (FrameLayout) activity.getActivity().findViewById(android.R.id.content);
            root.set((DrawerGestureLayout) content.getChildAt(0));
            var view = root.get();
            long time = SystemClock.uptimeMillis();
            // Sparse/coalesced input: the only MOVE may be consumed by interception.
            for (int i = 0; i <= 2; i++) {
                int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 2
                    ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                float y = view.getHeight() * (0.88f - 0.55f * i / 2f);
                var event = MotionEvent.obtain(time, time + i * 150, action,
                    view.getWidth() / 2f, y, 0);
                view.dispatchTouchEvent(event);
                event.recycle();
            }
        });
        SystemClock.sleep(700);
        instrumentation.runOnMainSync(() -> {
            assertEquals("Library did not open", 1f, root.get().getProgress(), .001f);
            assertEquals(android.view.View.VISIBLE, root.get().getChildAt(2).getVisibility());
        });
    }
    @Test public void nonSystemUiCannotUseBridge() throws Exception {
        Context caller = InstrumentationRegistry.getInstrumentation().getContext();
        var done = new CountDownLatch(1);
        var rejected = new java.util.concurrent.atomic.AtomicBoolean();
        var connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                try { IIoncherBridge.Stub.asInterface(binder).getProtocolVersion(); }
                catch (SecurityException expected) { rejected.set(true); }
                catch (android.os.RemoteException failed) { /* Does not satisfy identity rejection. */ }
                finally { done.countDown(); }
            }
            @Override public void onServiceDisconnected(ComponentName name) {}
        };
        var intent = new Intent().setComponent(new ComponentName(
            "dev.ioncher.launcher", "dev.ioncher.launcher.bridge.SystemUiBridgeService"));
        try {
            boolean bound = caller.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!bound) return;
            try {
                assertTrue("No Binder callback", done.await(5, TimeUnit.SECONDS));
                assertTrue("Bridge accepted app UID", rejected.get());
            } finally { caller.unbindService(connection); }
        } catch (SecurityException expected) {
            // Manifest STATUS_BAR_SERVICE prevents non-platform binding before Binder dispatch.
        }
    }
}
