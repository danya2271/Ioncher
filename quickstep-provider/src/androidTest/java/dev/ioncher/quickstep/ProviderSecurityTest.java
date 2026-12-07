package dev.ioncher.quickstep;

import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ProviderSecurityTest {
    @Test public void applicationUidCannotAttachDetachOrForgeHeartbeat() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertThrows(SecurityException.class, () -> ProviderState.attach(context, new Binder(), new Binder(), Build.VERSION.SDK_INT));
        assertThrows(SecurityException.class, () -> ProviderState.detach(context, new Binder()));
        assertThrows(SecurityException.class, () -> ProviderState.heartbeat(context, new Binder(), true, 1));
        assertNull(ProviderState.endpoint());
        assertFalse(ProviderState.active());
    }
    @Test public void activityManagerHealthDumpDoesNotCrashProvider() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = instrumentation.getTargetContext();
        var connected = new CountDownLatch(1);
        var endpoint = new AtomicReference<IBinder>();
        var connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                endpoint.set(service); connected.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) { endpoint.set(null); }
        };
        assertTrue(context.bindService(new Intent(context, ProviderControlService.class),
            connection, Context.BIND_AUTO_CREATE));
        try {
            assertTrue("Provider did not bind", connected.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 3; i++) {
                try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(
                        instrumentation.getUiAutomation().executeShellCommand(
                            "dumpsys activity service dev.ioncher.quickstep/.ProviderControlService"))) {
                    String output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    assertTrue(output, output.contains("IoncherConfiguredProvider active=false"));
                    assertTrue(output, output.contains("IoncherConfiguredProvider attached=false"));
                }
                assertNotNull("Health dump disconnected provider", endpoint.get());
                assertTrue("Health dump killed provider", endpoint.get().pingBinder());
            }
        } finally { context.unbindService(connection); }
    }
}
