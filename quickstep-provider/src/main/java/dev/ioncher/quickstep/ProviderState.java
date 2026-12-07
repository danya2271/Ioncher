package dev.ioncher.quickstep;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.RemoteException;

/** No framework-private API or input ownership lives in this system package. */
final class ProviderState {
    static final Object LOCK = new Object();
    private static IBinder owner, endpoint;
    private static IBinder.DeathRecipient death;
    private static long activeAt;
    private ProviderState() {}
    static void authenticate(Context context) {
        int uid = Binder.getCallingUid();
        try {
            var pm = context.getPackageManager();
            if (uid != pm.getPackageUid("com.android.systemui", 0) ||
                pm.checkSignatures("android", "com.android.systemui") != PackageManager.SIGNATURE_MATCH)
                throw new SecurityException("Platform SystemUI required");
        } catch (PackageManager.NameNotFoundException error) { throw new SecurityException(error); }
    }
    static boolean attach(Context context, IBinder lifetime, IBinder receiver, int sdk) throws RemoteException {
        authenticate(context);
        if (lifetime == null || receiver == null || sdk != Build.VERSION.SDK_INT || sdk < 34 || sdk > 37)
            throw new IllegalArgumentException("Invalid configured provider attachment");
        if (context.getPackageManager().checkSignatures(context.getPackageName(), "dev.ioncher.hook") !=
            PackageManager.SIGNATURE_MATCH) throw new SecurityException("Companion signer mismatch");
        synchronized (LOCK) {
            clear();
            IBinder.DeathRecipient recipient = () -> {
                synchronized (LOCK) { if (owner == lifetime) clear(); }
            };
            lifetime.linkToDeath(recipient, 0);
            owner = lifetime; endpoint = receiver; death = recipient;
            return true;
        }
    }
    static void detach(Context context, IBinder lifetime) {
        authenticate(context);
        synchronized (LOCK) { if (owner == lifetime) clear(); }
    }
    static IBinder endpoint() {
        synchronized (LOCK) { return endpoint != null && endpoint.isBinderAlive() ? endpoint : null; }
    }
    static void heartbeat(Context context, IBinder lifetime, boolean active, long uptime) {
        authenticate(context);
        long now = android.os.SystemClock.uptimeMillis();
        if (uptime < 1 || now - uptime < 0 || now - uptime > 1500)
            throw new IllegalArgumentException("Invalid provider heartbeat");
        synchronized (LOCK) {
            if (owner != lifetime || endpoint == null) throw new SecurityException("Provider owner changed");
            activeAt = active ? now : 0;
        }
    }
    static boolean active() {
        synchronized (LOCK) {
            return endpoint != null && endpoint.isBinderAlive() && activeAt > 0 &&
                android.os.SystemClock.uptimeMillis() - activeAt <= 2000;
        }
    }
    static boolean attached() {
        synchronized (LOCK) { return endpoint != null && endpoint.isBinderAlive(); }
    }
    private static void clear() {
        if (owner != null && death != null) owner.unlinkToDeath(death, 0);
        owner = endpoint = null; death = null; activeAt = 0;
    }
}
