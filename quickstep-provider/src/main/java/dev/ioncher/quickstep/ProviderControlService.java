package dev.ioncher.quickstep;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.RemoteException;
import dev.ioncher.bridge.IConfiguredProvider;

public final class ProviderControlService extends Service {
    private final IConfiguredProvider control = new IConfiguredProvider.Stub() {
        @Override public boolean attach(IBinder lifetime, IBinder endpoint, int sdk) throws RemoteException {
            return ProviderState.attach(ProviderControlService.this, lifetime, endpoint, sdk);
        }
        @Override public void detach(IBinder lifetime) { ProviderState.detach(ProviderControlService.this, lifetime); }
        @Override public void heartbeat(IBinder lifetime, boolean active, long uptime) {
            ProviderState.heartbeat(ProviderControlService.this, lifetime, active, uptime);
        }
    };
    @Override public IBinder onBind(Intent intent) { return control.asBinder(); }
    @Override protected void dump(java.io.FileDescriptor fd, java.io.PrintWriter writer, String[] args) {
        // ActivityManager authorizes dumps before ActivityThread dispatches this callback
        // on the app main thread. There is no incoming Binder caller to check here.
        // Expose only health flags; control operations authenticate on every Binder call.
        writer.println("IoncherConfiguredProvider active=" + ProviderState.active());
        writer.println("IoncherConfiguredProvider attached=" + ProviderState.attached());
    }
}
