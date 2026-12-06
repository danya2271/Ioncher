package dev.ioncher.hook;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OverviewProviderTest {
    public interface Base extends IInterface {
        void onOverviewToggle();
        void onOverviewShown(boolean altTab);
        void onOverviewHidden(boolean altTab, boolean home);
    }
    public interface Api34 extends Base { void onSystemUiStateChanged(int flags); }
    public interface Api35 extends Base { void onSystemUiStateChanged(long flags); }
    @Test public void validatesExactStateFlagWidthAndRejectsUnknownVersions() throws Exception {
        OverviewProvider.validate(Api34.class, 34);
        OverviewProvider.validate(Api35.class, 35);
        assertThrows(NoSuchMethodException.class, () -> OverviewProvider.validate(Api34.class, 35));
        assertThrows(NoSuchMethodException.class, () -> OverviewProvider.validate(Api35.class, 34));
        assertThrows(NoSuchMethodException.class, () -> OverviewProvider.validate(Api35.class, 36));
        assertThrows(NoSuchMethodException.class, () -> OverviewProvider.validate(Api35.class, 38));
        assertThrows(NoSuchMethodException.class, () -> OverviewProvider.validate(Object.class, 34));
    }
    public static final class Service { private Api34 mOverviewProxy; }
    @Test public void localEndpointPreservesBinderIdentityAndForwardsOtherCallbacksOnce() throws Exception {
        final int[] flags = {0}, calls = {0};
        Binder binder = new Binder();
        Api34 stock = new Api34() {
            @Override public IBinder asBinder() { return binder; }
            @Override public void onOverviewToggle() {}
            @Override public void onOverviewShown(boolean altTab) {}
            @Override public void onOverviewHidden(boolean altTab, boolean home) {}
            @Override public void onSystemUiStateChanged(int value) { flags[0] = value; calls[0]++; }
        };
        Service service = new Service(); service.mOverviewProxy = stock;
        OverviewProvider provider = new OverviewProvider();
        var owner = OverviewProvider.class.getDeclaredField("service"); owner.setAccessible(true); owner.set(provider, service);
        var field = OverviewProvider.class.getDeclaredField("proxyField"); field.setAccessible(true);
        var proxy = Service.class.getDeclaredField("mOverviewProxy"); proxy.setAccessible(true); field.set(provider, proxy);
        provider.reserve(); provider.activate();
        assertNotSame(stock, service.mOverviewProxy);
        assertSame(binder, service.mOverviewProxy.asBinder());
        service.mOverviewProxy.onSystemUiStateChanged(123);
        assertEquals(123, flags[0]); assertEquals(1, calls[0]);
        provider.release(); provider.release();
        assertSame(stock, service.mOverviewProxy);
    }
}
