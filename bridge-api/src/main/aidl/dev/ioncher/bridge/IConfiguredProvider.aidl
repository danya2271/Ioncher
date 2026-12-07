package dev.ioncher.bridge;

/** Private, authenticated setup channel. The endpoint is owned by SystemUI. */
interface IConfiguredProvider {
    boolean attach(IBinder lifetime, IBinder endpoint, int sdk);
    oneway void detach(IBinder lifetime);
    oneway void heartbeat(IBinder lifetime, boolean active, long uptime);
}
