package dev.ioncher.bridge;

/** Java owns lifecycle; C++ owns the input ownership policy. IDs are registry keys, never pointers. */
public final class QuickstepHandoff implements AutoCloseable {
    public static final int REQUEST = 0, STOCK_RELEASED = 1, CLIENT_READY = 2, ROLLBACK = 3,
        SESSION_DRAINED = 4, CLIENT_RELEASED = 5, STOCK_READY = 6, TICK = 7, STOCK_RETAINED = 8;
    public static final int STOCK = 0, STOPPING = 1, STARTING = 2, ACTIVE = 3, DRAINING = 4,
        DISPOSING = 5, RESTORING = 6, BLOCKED = 7;
    public static final int NONE = 0, STOP_STOCK = 1, START_CLIENT = 2, DRAIN_CLIENT = 3,
        DISPOSE_CLIENT = 4, RESTORE_STOCK = 5, BLOCK_RECOVERY = 6;
    public static final int ALL_PROOFS = 63;
    private final long[] state = new long[3];
    private long id;
    public QuickstepHandoff() {
        if (!NativeMotion.available()) throw new IllegalStateException("Native ownership policy unavailable");
        id = create();
    }
    public synchronized int advance(int event, long generation, long uptime, int proofs) {
        if (id == 0) throw new IllegalStateException("Ownership policy closed");
        step(id, event, generation, uptime, proofs, state);
        return (int) state[0];
    }
    public synchronized int phase() { return (int) state[1]; }
    public synchronized long generation() { return state[2]; }
    @Override public synchronized void close() { if (id != 0) { destroy(id); id = 0; } }
    private static native long create();
    private static native void destroy(long id);
    private static native void step(long id, int event, long generation, long uptime, int proofs, long[] result);
}
