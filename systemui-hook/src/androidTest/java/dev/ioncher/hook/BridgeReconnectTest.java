package dev.ioncher.hook;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BridgeReconnectTest {
    private static final class RecordingContext extends ContextWrapper {
        int binds, unbinds;
        RecordingContext(Context context) { super(context); }
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            binds++; return true;
        }
        @Override public void unbindService(ServiceConnection connection) { unbinds++; }
    }
    @Test public void disconnectedButStillBoundServiceCanReconnectAndDoesNotUnbindTwice() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = new RecordingContext(instrumentation.getTargetContext());
        var handler = new Handler(Looper.getMainLooper());
        var bridge = new BridgeClient(context, handler, handler, "reconnection fixture");
        var bound = BridgeClient.class.getDeclaredField("bound"); bound.setAccessible(true);
        var disconnect = BridgeClient.class.getDeclaredMethod("disconnect"); disconnect.setAccessible(true);
        try {
            instrumentation.runOnMainSync(() -> {
                try { bound.setBoolean(bridge,true); disconnect.invoke(bridge); disconnect.invoke(bridge); }
                catch(Exception error) { throw new AssertionError(error); }
            });
            instrumentation.waitForIdleSync();
            assertEquals(1,context.unbinds);assertFalse(bound.getBoolean(bridge));
            handler.removeCallbacksAndMessages(null);
            bridge.bind();instrumentation.waitForIdleSync();
            assertEquals("Reconnect stayed stuck at bound=true",1,context.binds);
            assertTrue(bound.getBoolean(bridge));
        } finally { handler.removeCallbacksAndMessages(null); }
    }
}
