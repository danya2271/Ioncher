package dev.ioncher.quickstep;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** The system binds this package as Quickstep; SystemUI supplies the versioned endpoint. */
public final class QuickstepService extends Service {
    private final Binder relay = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            ProviderState.authenticate(QuickstepService.this);
            if (code == IBinder.INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(Build.VERSION.SDK_INT >= 36 ?
                    "com.android.systemui.shared.recents.ILauncherProxy" :
                    "com.android.systemui.shared.recents.IOverviewProxy");
                return true;
            }
            if (code < IBinder.FIRST_CALL_TRANSACTION || code > IBinder.FIRST_CALL_TRANSACTION + 64 ||
                data.dataSize() > 131072 || (flags & IBinder.FLAG_ONEWAY) == 0)
                throw new IllegalArgumentException("Invalid Quickstep transaction");
            IBinder target = ProviderState.endpoint();
            if (target == null) throw new RemoteException("SystemUI endpoint not attached");
            return target.transact(code, data, reply, flags);
        }
    };
    @Override public IBinder onBind(Intent intent) { return relay; }
}
