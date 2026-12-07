package dev.ioncher.bridge;

// One launch attempt only. A successful claim excludes the ordinary launch deadline.
interface ILaunchClaim {
    boolean claim(long requestUptime);
    oneway void aborted(long requestUptime);
}
