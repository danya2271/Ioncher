package dev.ioncher.hook;

import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceControl;
import dev.ioncher.bridge.IHomeIconsReady;
import java.util.concurrent.Executor;

/** Hide the old HOME buffer until the client submits its icon-free replacement. Shell only. */
final class ShellHomeIcons implements AutoCloseable {
    private final BridgeClient client;
    private final long id;
    private final boolean recents;
    private final boolean maskUntilReady;
    private final Executor shell;
    private final Handler owner = new Handler(Looper.myLooper());
    private final Runnable unavailable;
    private SurfaceControl home;
    private float alpha = 1f;
    private int generation;
    private boolean ready, closed, releasing;
    private String[] packages = new String[0];
    private java.util.Set<String> confirmed = java.util.Set.of();
    private final Runnable release = this::close;
    private Runnable handoffComplete;
    private final Runnable handoffTimeout = this::finishHandoff;
    private final Runnable renew = new Runnable() {
        @Override public void run() {
            if (closed || releasing) return;
            // Renew metadata only: no frame IPC, no hiding an already committed HOME.
            client.homeIconState(id, recents, packages, null);
            owner.postDelayed(this, recents ? 5000 : 500);
        }
    };
    ShellHomeIcons(BridgeClient client, long id, boolean recents, boolean maskUntilReady,
                   Executor shell, Runnable unavailable) {
        this.client = client; this.id = id; this.recents = recents; this.maskUntilReady = maskUntilReady;
        this.shell = shell; this.unavailable = unavailable;
    }
    boolean keepsHidden(String target) {
        return !closed && !releasing && confirmed.contains(target);
    }
    boolean canReplaceIcon(String app) {
        return !closed && !releasing && (confirmed.contains(app) || (maskUntilReady && !ready));
    }
    void hide(String[] packages) { hide(packages, false); }
    void hide(String[] packages, boolean hiddenInCurrentBuffer) {
        update(packages, hiddenInCurrentBuffer, false);
    }
    /** Keep the already prepared HOME buffer visible while a joined app hides its icon. */
    void extend(String[] packages) { update(packages, false, true); }
    private void update(String[] packages, boolean hiddenInCurrentBuffer, boolean extend) {
        if (closed || releasing) return;
        this.packages = packages.clone();
        owner.removeCallbacks(renew);
        owner.postDelayed(renew, recents ? 5000 : 500);
        int token = ++generation;
        if (!extend) {
            ready = hiddenInCurrentBuffer;
            confirmed = ready ? java.util.Set.copyOf(java.util.Arrays.asList(packages)) : java.util.Set.of();
        }
        apply();
        owner.removeCallbacks(unavailable);
        // HOME may already be stopped during OPEN. Never gate opening on its renderer.
        if (maskUntilReady && !ready) owner.postDelayed(unavailable, 700);
        client.homeIconState(id, recents, packages, new IHomeIconsReady.Stub() {
            @Override public void ready(long session) {
                client.authenticateLauncher();
                if (session != id) return;
                shell.execute(() -> {
                    if (closed || releasing || token != generation) return;
                    confirmed = java.util.Set.copyOf(java.util.Arrays.asList(ShellHomeIcons.this.packages));
                    if (ready) return;
                    ready = true;
                    owner.removeCallbacks(unavailable);
                    apply();
                });
            }
        });
    }
    void frame(SurfaceControl.Transaction tx, SurfaceControl surface, float value) {
        home = surface; alpha = value;
        if (home != null && home.isValid()) tx.setAlpha(home, ready || !maskUntilReady ? alpha : 0f);
    }
    private void apply() {
        if (home == null || !home.isValid()) return;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setAlpha(home, ready || !maskUntilReady ? alpha : 0f).apply();
        } catch (RuntimeException error) { unavailable.run(); }
    }
    /** At the terminal pose, keep flying artwork until HOME submits the revealed icon. */
    void handoff(Runnable completed) {
        if (closed) { completed.run(); return; }
        if (releasing) throw new IllegalStateException("Icon handoff already started");
        releasing = true;
        generation++; // A delayed hide ack must not write HOME during handoff.
        owner.removeCallbacks(renew);
        owner.removeCallbacks(unavailable);
        handoffComplete = completed;
        owner.postDelayed(handoffTimeout, 160);
        client.homeIconState(id, recents, new String[0], new IHomeIconsReady.Stub() {
            @Override public void ready(long session) {
                client.authenticateLauncher();
                if (session == id) shell.execute(ShellHomeIcons.this::finishHandoff);
            }
        });
    }
    private void finishHandoff() {
        Runnable completed = handoffComplete;
        if (completed == null) return;
        handoffComplete = null;
        owner.removeCallbacks(handoffTimeout);
        closed = true;
        completed.run();
    }
    void releaseAfter(SurfaceControl.Transaction transaction) {
        if (closed) return;
        // Keep the lease until Shell's final cleanup removes the flying artwork.
        releasing = true;
        owner.removeCallbacks(renew);
        owner.removeCallbacks(unavailable);
        owner.postDelayed(release, 160);
        if (transaction != null) transaction.addTransactionCommittedListener(shell, this::close);
    }
    @Override public void close() {
        if (closed) return;
        closed = true; generation++;
        owner.removeCallbacks(release);
        owner.removeCallbacks(renew);
        owner.removeCallbacks(unavailable);
        client.homeIconState(id, recents, new String[0], null);
        finishHandoff();
    }
}
