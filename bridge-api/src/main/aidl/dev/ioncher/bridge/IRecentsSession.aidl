package dev.ioncher.bridge;

// Commands are authenticated again in SystemUI. The session owns completion.
interface IRecentsSession {
    oneway void frame(long id, float progress, float cornerRadius);
    oneway void finish(long id, boolean toHome);
    oneway void launchTask(long id, int taskId);
}
