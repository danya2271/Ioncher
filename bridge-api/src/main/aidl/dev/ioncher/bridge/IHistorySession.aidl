package dev.ioncher.bridge;

import dev.ioncher.bridge.ITaskThumbnail;
import android.graphics.Rect;

/** IDs authorize only tasks in this session's current-user catalogue. No surface handles. */
interface IHistorySession {
    oneway void finish(long id);
    oneway void launchTask(long id, int taskId, in Rect card, float cornerRadius);
    oneway void dismissTask(long id, int taskId);
    oneway void requestThumbnail(long id, int taskId, in ITaskThumbnail callback);
}
