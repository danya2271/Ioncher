package dev.ioncher.hook;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PendingRecentsCancelTest {
    interface Runner extends IInterface {}
    static final class Controller {
        private Runner mListener;
        int cancels;
        boolean toHome, screenshots;
        Controller(IBinder binder) { mListener = () -> binder; }
        private void cancel(boolean home, boolean capture, String reason) {
            cancels++;
            toHome = home;
            screenshots = capture;
            assertFalse(reason.isEmpty());
        }
    }
    static final class Handler {
        private final ArrayList<Controller> mControllers = new ArrayList<>();
    }
    static final class BadController {
        private Object mListener;
        private void cancel(boolean home, boolean capture, String reason) {}
    }
    static final class Android14Controller {
        private Runner mListener;
        int cancels;
        boolean toHome, screenshots;
        Android14Controller(IBinder binder) { mListener = () -> binder; }
        private void cancel(String reason, boolean home, boolean capture) {
            assertFalse(reason.isEmpty());
            cancels++;
            toHome = home;
            screenshots = capture;
        }
    }
    static final class Android14Handler {
        private final ArrayList<Android14Controller> mControllers = new ArrayList<>();
    }
    private PendingRecentsCancel contract() throws ReflectiveOperationException {
        return new PendingRecentsCancel(Handler.class, Controller.class, Runner.class);
    }
    @Test public void cancelsOnlyExactOwnedRunnerAndReturnsToApp() throws Exception {
        IBinder owned = new Binder();
        Handler handler = new Handler();
        Controller stock = new Controller(new Binder()), target = new Controller(owned);
        handler.mControllers.add(stock);
        handler.mControllers.add(target);
        assertTrue(contract().cancel(handler, owned));
        assertEquals(0, stock.cancels);
        assertEquals(1, target.cancels);
        assertFalse(target.toHome);
        assertFalse(target.screenshots);
    }
    @Test public void absentAndCleanedRunnerLeaveStockUntouched() throws Exception {
        Handler handler = new Handler();
        Controller stock = new Controller(new Binder());
        handler.mControllers.add(stock);
        assertFalse(contract().cancel(handler, new Binder()));
        stock.mListener = null;
        assertFalse(contract().cancel(handler, new Binder()));
        assertEquals(0, stock.cancels);
    }
    @Test public void ambiguityAndUnboundedControllersHaveNoSideEffects() throws Exception {
        Handler handler = new Handler();
        IBinder owned = new Binder();
        handler.mControllers.add(new Controller(owned));
        handler.mControllers.add(new Controller(owned));
        PendingRecentsCancel contract = contract();
        assertThrows(IllegalStateException.class, () -> contract.cancel(handler, owned));
        assertEquals(0, handler.mControllers.get(0).cancels);
        assertEquals(0, handler.mControllers.get(1).cancels);
        handler.mControllers.clear();
        for (int i = 0; i < 33; i++) handler.mControllers.add(new Controller(new Binder()));
        assertThrows(IllegalStateException.class, () -> contract.cancel(handler, owned));
    }
    @Test public void unknownListenerTypeRejectsRecoveryContract() {
        assertThrows(NoSuchMethodException.class, () ->
            new PendingRecentsCancel(Handler.class, BadController.class, Runner.class));
    }
    @Test public void optimizedAndroid14ArgumentOrderIsSupported() throws Exception {
        IBinder owned = new Binder();
        Android14Handler handler = new Android14Handler();
        Android14Controller target = new Android14Controller(owned);
        handler.mControllers.add(target);
        assertTrue(new PendingRecentsCancel(Android14Handler.class, Android14Controller.class,
            Runner.class).cancel(handler, owned));
        assertEquals(1, target.cancels);
        assertFalse(target.toHome);
        assertFalse(target.screenshots);
    }
}
