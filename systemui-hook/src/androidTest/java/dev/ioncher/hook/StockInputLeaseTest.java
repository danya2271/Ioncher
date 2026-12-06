package dev.ioncher.hook;

import android.os.Binder;
import android.os.IBinder;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.android.quickstep.TouchInteractionService;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class StockInputLeaseTest {
    private static final class Runtime implements HookRuntime {
        final Map<Method, Before> before = new HashMap<>();
        @Override public void before(Method method, Before callback) { before.put(method, callback); }
        @Override public void beforeConstructor(Constructor<?> ctor, Before callback) {}
        @Override public void afterSuccess(Method method, After callback) {}
    }
    private static final class Fixture {
        final Runtime runtime = new Runtime();
        final StockInputLease lease = new StockInputLease();
        final TouchInteractionService stock = new TouchInteractionService();
        Fixture() throws Exception {
            lease.install(runtime, InstrumentationRegistry.getInstrumentation().getContext().getClassLoader());
            Field service = StockInputLease.class.getDeclaredField("service");
            service.setAccessible(true); service.set(lease, stock);
            assertEquals("Incomplete disposal contract", 2, runtime.before.size());
        }
        boolean suspend(long id, IBinder owner) throws Exception {
            return (Boolean) call("suspendLocal", new Class<?>[]{long.class, IBinder.class}, id, owner);
        }
        boolean resume(long id) throws Exception { return (Boolean) call("resumeLocal", new Class<?>[]{long.class}, id); }
        Object call(String name, Class<?>[] types, Object... args) throws Exception {
            Method method = StockInputLease.class.getDeclaredMethod(name, types); method.setAccessible(true);
            return method.invoke(lease, args);
        }
    }
    @Test public void disposalProofBlocksStockRecreationUntilMatchingRestore() throws Exception {
        Fixture f = new Fixture();
        assertTrue(f.suspend(4, new Binder()));
        assertNull(f.stock.mInputMonitorCompat);
        assertNull(f.stock.mInputEventReceiver);
        assertFalse(f.stock.mInputConsumer.isRegistered());
        for (var entry : f.runtime.before.entrySet()) {
            Object owner = entry.getKey().getName().equals("initInputMonitor") ? f.stock : f.stock.mInputConsumer;
            assertTrue(entry.getValue().invoke(owner, new Object[]{"configuration change"}).skipOriginal());
        }
        assertFalse(f.resume(3));
        assertNull(f.stock.mInputMonitorCompat);
        assertTrue(f.resume(4));
        assertNotNull(f.stock.mInputMonitorCompat);
        assertNotNull(f.stock.mInputEventReceiver);
        assertTrue(f.stock.mInputConsumer.isRegistered());
        assertFalse(f.resume(4));
    }
    @Test public void runningRecentsAndMultiDisplayAreRefusedWithoutDisposal() throws Exception {
        for (boolean multiDisplay : new boolean[]{false, true}) {
            Fixture f = new Fixture();
            if (multiDisplay) f.stock.mInputMonitorDisplayModel = new Object();
            else f.stock.mTaskAnimationManager.running = true;
            assertFalse(f.suspend(1, new Binder()));
            assertNotNull(f.stock.mInputMonitorCompat);
            assertNotNull(f.stock.mInputEventReceiver);
            assertTrue(f.stock.mInputConsumer.isRegistered());
        }
    }
    @Test public void sameOwnerCannotReplayButNewSystemUiLifetimeCanRestartGeneration() throws Exception {
        Fixture f = new Fixture(); Binder first = new Binder();
        assertTrue(f.suspend(10, first)); assertTrue(f.resume(10));
        assertFalse(f.suspend(10, first));
        assertFalse(f.suspend(9, first));
        assertTrue(f.suspend(1, new Binder())); assertTrue(f.resume(1));
    }
    @Test public void disposalExceptionNeverConfirmsStockRetained() throws Exception {
        Fixture f = new Fixture(); f.stock.failDisposal = true;
        InvocationTargetException error = assertThrows(InvocationTargetException.class, () -> f.suspend(1, new Binder()));
        assertTrue(error.getCause() instanceof InvocationTargetException);
        assertTrue(f.runtime.before.values().stream().allMatch(callback ->
            callback.invoke(f.stock, new Object[]{"reinit"}).skipOriginal() ||
            callback.invoke(f.stock.mInputConsumer, new Object[0]).skipOriginal()));
        f.stock.failDisposal = false;
        assertTrue(f.resume(1));
    }
    @Test public void binderControlRejectsNonSystemUiEvenWithLeaseCapability() throws Exception {
        Fixture f = new Fixture();
        Field context = StockInputLease.class.getDeclaredField("context"); context.setAccessible(true);
        context.set(f.lease, InstrumentationRegistry.getInstrumentation().getTargetContext());
        Field control = StockInputLease.class.getDeclaredField("control"); control.setAccessible(true);
        dev.ioncher.bridge.IQuickstepControl endpoint = (dev.ioncher.bridge.IQuickstepControl) control.get(f.lease);
        dev.ioncher.bridge.IQuickstepAck reply = new dev.ioncher.bridge.IQuickstepAck.Stub() {
            @Override public void completed(long generation, boolean success) { fail("Unauthorized ack"); }
        };
        assertThrows(SecurityException.class, () -> endpoint.suspendInput(1, new Binder(), reply));
        assertThrows(SecurityException.class, () -> endpoint.resumeInput(1, reply));
        assertNotNull(f.stock.mInputMonitorCompat);
        assertTrue(f.stock.mInputConsumer.isRegistered());
    }
}
