package dev.ioncher.hook;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import dev.ioncher.bridge.IQuickstepAck;
import dev.ioncher.bridge.IQuickstepControl;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.QuickstepHandoff;

/** Android effects around the native single-owner policy. Every mutation runs on main. */
final class StandaloneQuickstep {
    private final Context context;
    private final Handler main;
    private final BridgeClient client;
    private final InteractiveRecents recents;
    private final OverviewProvider overview;
    private final QuickstepHandoff policy;
    private final ProviderInput input;
    private final HistoryOverview history;
    private final Binder lifetime = new Binder();
    private IQuickstepControl control;
    private boolean failed;
    private long nextEligibilityCheck;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!main.postDelayed(this, 100)) { rollback(); return; }
            advance(QuickstepHandoff.TICK, policy.generation(), 0);
            long now = SystemClock.uptimeMillis();
            if (now < nextEligibilityCheck) return;
            nextEligibilityCheck = now + 500;
            if (policy.phase() == QuickstepHandoff.ACTIVE) history.checkForeground();
            if (policy.phase() == QuickstepHandoff.STOCK && !failed && eligible() && overview.ready()) {
                IQuickstepControl candidate = client.quickstepControl();
                if (candidate != null && candidate.asBinder().isBinderAlive()) {
                    control = candidate;
                    advance(QuickstepHandoff.REQUEST, 0, QuickstepHandoff.ALL_PROOFS);
                }
            } else if (policy.phase() == QuickstepHandoff.ACTIVE &&
                (!eligible() || control == null || !control.asBinder().isBinderAlive())) rollback();
        }
    };
    StandaloneQuickstep(Context context, ClassLoader loader, Handler main, BridgeClient client,
                       InteractiveRecents recents, OverviewProvider overview) throws ReflectiveOperationException {
        this.context = context; this.main = main; this.client = client;
        this.recents = recents; this.overview = overview;
        policy = new QuickstepHandoff();
        history = new HistoryOverview(context, main, client,
            () -> policy.phase() == QuickstepHandoff.ACTIVE && eligible());
        recents.history(history);
        client.overviewAction(() -> {
            if (policy.phase() == QuickstepHandoff.ACTIVE && eligible()) recents.showOverview(false);
        });
        input = new ProviderInput(context, loader, recents, () -> main.post(this::rollback));
        overview.configure(main, recents, () -> main.post(this::rollback));
    }
    void start() { main.post(tick); }
    void clientDied() { main.post(this::rollback); }
    private boolean eligible() {
        if (!client.standaloneRequested() || !client.recentsClientReady() || !recents.available()) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked()) return false;
        android.graphics.Rect bounds = context.getSystemService(android.view.WindowManager.class)
            .getMaximumWindowMetrics().getBounds();
        if (bounds.width() >= bounds.height()) return false;
        // Each stock lease adapter is single-user/default-display until separately validated.
        if (!android.os.Process.myUserHandle().equals(android.os.UserHandle.getUserHandleForUid(0)) ||
            !overview.primaryUser()) return false;
        int mode = context.getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
        if (mode == 0 || context.getResources().getInteger(mode) != 2) return false;
        var home = context.getPackageManager().resolveActivity(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        return home != null && Protocol.LAUNCHER_PACKAGE.equals(home.activityInfo.packageName);
    }
    private void rollback() {
        client.standaloneActive(false);
        advance(QuickstepHandoff.ROLLBACK, policy.generation(), 0);
    }
    private IQuickstepAck ack(long expected, int event) {
        return new IQuickstepAck.Stub() {
            @Override public void completed(long generation, boolean success) {
                int uid = Binder.getCallingUid();
                try {
                    if (uid != context.getPackageManager().getPackageUid(Protocol.QUICKSTEP_PACKAGE, 0))
                        throw new SecurityException("Stock Quickstep acknowledgement required");
                } catch (PackageManager.NameNotFoundException error) { throw new SecurityException(error); }
                if (generation != expected) throw new IllegalArgumentException("Stale acknowledgement");
                main.post(() -> {
                    if (generation != policy.generation()) return;
                    int expectedPhase = event == QuickstepHandoff.STOCK_RELEASED
                        ? QuickstepHandoff.STOPPING : QuickstepHandoff.RESTORING;
                    if (policy.phase() != expectedPhase) return;
                    if (success) advance(event, generation, 0);
                    else {
                        failed = true;
                        Log.e("IoncherHook", "Quickstep channel operation refused; no ownership assumed");
                        if (event == QuickstepHandoff.STOCK_RELEASED) {
                            advance(QuickstepHandoff.STOCK_RETAINED, generation, 0);
                            try { overview.release(); }
                            catch (ReflectiveOperationException error) { Log.e("IoncherHook", "Overview release failed", error); }
                        }
                    }
                });
            }
        };
    }
    private void advance(int event, long generation, int proofs) {
        int action = policy.advance(event, generation, SystemClock.uptimeMillis(), proofs);
        long id = policy.generation();
        try {
            switch (action) {
                case QuickstepHandoff.STOP_STOCK:
                    overview.reserve();
                    client.worker(() -> {
                        try { control.suspendInput(id, lifetime, ack(id, QuickstepHandoff.STOCK_RELEASED)); }
                        catch (android.os.RemoteException | RuntimeException error) { main.post(this::rollback); }
                    });
                    break;
                case QuickstepHandoff.START_CLIENT:
                    if (!eligible()) { rollback(); break; }
                    input.start();
                    overview.activate();
                    client.standaloneActive(true);
                    client.publishProviderState(true);
                    advance(QuickstepHandoff.CLIENT_READY, id, 0);
                    Log.i("IoncherHook", "Standalone Quickstep input active; stock channels released");
                    break;
                case QuickstepHandoff.DRAIN_CLIENT:
                    input.pause();
                    overview.pause();
                    history.close();
                    client.standaloneActive(false);
                    client.publishProviderState(false);
                    recents.stopAndDrain(() -> advance(QuickstepHandoff.SESSION_DRAINED, id, 0));
                    break;
                case QuickstepHandoff.DISPOSE_CLIENT:
                    input.dispose();
                    overview.release();
                    advance(QuickstepHandoff.CLIENT_RELEASED, id, 0);
                    break;
                case QuickstepHandoff.RESTORE_STOCK:
                    overview.release();
                    client.worker(() -> {
                        try { control.resumeInput(id, ack(id, QuickstepHandoff.STOCK_READY)); }
                        catch (android.os.RemoteException | RuntimeException error) {
                            Log.e("IoncherHook", "Stock input restore IPC failed", error);
                        }
                    });
                    break;
                case QuickstepHandoff.BLOCK_RECOVERY:
                    input.pause();
                    overview.pause();
                    client.standaloneActive(false);
                    failed = true;
                    // Never create a second owner after an unconfirmed channel operation.
                    Log.e("IoncherHook", "Quickstep recovery unconfirmed; acquisition blocked until SystemUI restart");
                    break;
                default: break;
            }
            if (event == QuickstepHandoff.STOCK_READY && policy.phase() == QuickstepHandoff.STOCK)
                overview.reconnect();
        } catch (ReflectiveOperationException | RuntimeException error) {
            failed = true;
            Log.e("IoncherHook", "Standalone Quickstep effect failed; draining before restore", error);
            if (policy.phase() == QuickstepHandoff.STARTING || policy.phase() == QuickstepHandoff.ACTIVE) rollback();
        }
    }
}
