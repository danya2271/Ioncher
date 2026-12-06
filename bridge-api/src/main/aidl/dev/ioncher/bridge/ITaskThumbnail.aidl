package dev.ioncher.bridge;

import android.graphics.Bitmap;

/** Bounded software copy of an existing system snapshot; never forces a new capture. */
oneway interface ITaskThumbnail {
    void thumbnail(long id, int taskId, in Bitmap image);
}
