package dev.ioncher.hook;

import android.app.ActivityManager;
import android.content.ComponentName;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ConfiguredStockServiceTest {
    private static final ComponentName STOCK = new ComponentName(
        "com.android.launcher3", "com.android.quickstep.RecentsActivity");

    private static ActivityManager.RunningServiceInfo service(int pid) {
        var info = new ActivityManager.RunningServiceInfo();
        info.service = new ComponentName(STOCK.getPackageName(),
            "com.android.quickstep.TouchInteractionService");
        info.pid = pid;
        return info;
    }
    @Test public void dormantNonAutoCreateConnectionDoesNotKeepStockAlive() {
        var info = service(0);
        info.clientCount = 1;
        assertFalse(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
    }
    @Test public void liveServiceBlocksAcquisitionEvenWithoutReportedClients() {
        assertTrue(ConfiguredQuickstep.stockInputServiceRunning(service(3411), STOCK));
    }
    @Test public void startedOrRestartingServiceStillBlocksWithoutProcess() {
        var info = service(0);
        info.started = true;
        assertTrue(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
        info.started = false;
        info.restarting = 1000;
        assertTrue(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
    }
    @Test public void unrelatedServicesDoNotBlockStockDisposal() {
        var info = service(4000);
        info.service = new ComponentName("dev.ioncher.quickstep", "com.android.quickstep.TouchInteractionService");
        assertFalse(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
        info.service = new ComponentName(STOCK.getPackageName(), "com.android.quickstep.OtherService");
        assertFalse(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
        info.service = null;
        assertFalse(ConfiguredQuickstep.stockInputServiceRunning(info, STOCK));
    }
}
