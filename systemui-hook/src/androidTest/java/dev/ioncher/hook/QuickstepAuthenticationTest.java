package dev.ioncher.hook;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.IQuickstepInput;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QuickstepAuthenticationTest {
    private static final class DeniedContext extends ContextWrapper {
        int packageReads;
        DeniedContext(Context context) { super(context); }
        @Override public PackageManager getPackageManager() {
            packageReads++;
            throw new SecurityException("Privilege/configuration changed");
        }
    }
    private static final class Fixture {
        final DeniedContext context;
        final InteractiveRecents recents;
        final IQuickstepInput input;
        Fixture() {
            context = new DeniedContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
            var main = new Handler(Looper.getMainLooper());
            recents = new InteractiveRecents(context, main,
                new BridgeClient(context, main, main, "authentication fixture"), new RecentsAccess());
            input = recents.input;
        }
        void uid(int value) throws Exception {
            PrivateAccess.field(InteractiveRecents.class, "quickstepUid").setInt(recents, value);
        }
        void motion() throws Exception {
            long now = SystemClock.uptimeMillis();
            input.updateGesture(42, 2, 100, 100, now);
            input.overviewInput(42, 2, 100, 100, now, now);
        }
    }
    @Test public void touchSamplesCheckCallerUidWithoutAnyPackageManagerWork() throws Exception {
        var f = new Fixture();
        f.uid(Process.myUid());
        for (int i = 0; i < 50; i++) f.motion();
        assertFalse(f.input.beginHomeTap(42, 100, 100, SystemClock.uptimeMillis()));
        assertThrows(IllegalArgumentException.class, () ->
            f.input.beginHomeTap(42, Float.NaN, 100, SystemClock.uptimeMillis()));
        assertEquals(0, f.context.packageReads);
        f.uid(Process.myUid() + 1);
        assertThrows(SecurityException.class, f::motion);
        assertThrows(SecurityException.class, () -> f.input.beginHomeTap(42, 100, 100, SystemClock.uptimeMillis()));
        assertThrows(SecurityException.class, () ->
            f.input.overviewInput(42, 2, 100, 100, 1, 1));
        f.uid(-1);
        assertThrows(SecurityException.class, f::motion);
        assertEquals(0, f.context.packageReads);
    }
    @Test public void failedAdmissionRefreshInvalidatesPreviouslyTrustedUid() throws Exception {
        var f = new Fixture();
        f.uid(Process.myUid());
        assertThrows(SecurityException.class, () ->
            f.input.beginGesture(100, 100, SystemClock.uptimeMillis(), new android.os.Binder()));
        assertEquals(1, f.context.packageReads);
        assertThrows(SecurityException.class, f::motion);
        assertEquals(1, f.context.packageReads);
    }
    @Test public void protocolHandshakeRevalidatesPrivilegeAndRejectsStaleIdentity() throws Exception {
        var f = new Fixture();
        f.uid(Process.myUid());
        assertThrows(SecurityException.class, f.input::getProtocolVersion);
        assertEquals(1, f.context.packageReads);
        assertThrows(SecurityException.class, f::motion);
        assertEquals(1, f.context.packageReads);
    }
}
