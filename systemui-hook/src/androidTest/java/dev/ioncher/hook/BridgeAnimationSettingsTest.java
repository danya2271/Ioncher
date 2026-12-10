package dev.ioncher.hook;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.ISystemUiSession;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BridgeAnimationSettingsTest {
    @Test public void authenticatedUpdatesAreImmediateBoundedAndOrdered() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var handler = new Handler(Looper.getMainLooper());
        var client = new BridgeClient(context, handler, handler, "animation settings fixture");
        var session = (ISystemUiSession) PrivateAccess.get(client, "session");
        var uid = PrivateAccess.field(BridgeClient.class, "launcherUid");
        uid.setInt(client, Process.myUid() + 1);
        long revision = SystemClock.elapsedRealtimeNanos();
        assertThrows(SecurityException.class, () -> session.setAnimationSettings(revision, 15, 20, 55, 120));
        assertEquals(AnimationSettings.DEFAULT, client.animationSettings());

        uid.setInt(client, Process.myUid());
        session.setAnimationSettings(revision, 15, 20, 55, 120);
        var current = new AnimationSettings(15, 20, 55, 120);
        assertEquals(current, client.animationSettings());
        session.setAnimationSettings(revision - 1, 40, 28, 100, 100);
        assertThrows(IllegalArgumentException.class, () -> session.setAnimationSettings(revision + 1, 41, 20, 55, 120));
        assertThrows(IllegalArgumentException.class, () -> session.setAnimationSettings(Long.MAX_VALUE, 15, 20, 55, 120));
        assertEquals(current, client.animationSettings());
        session.setAnimationSettings(SystemClock.elapsedRealtimeNanos(), 0, 0, 0, 140);
        assertEquals(new AnimationSettings(0, 0, 0, 140), client.animationSettings());
    }
}
