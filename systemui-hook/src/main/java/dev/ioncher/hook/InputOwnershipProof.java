package dev.ioncher.hook;

import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Read-only InputDispatcher proof. Never retain or log input tokens or surface handles. */
final class InputOwnershipProof {
    static boolean stockReleased() throws Exception {
        IBinder input = (IBinder) Class.forName("android.os.ServiceManager")
            .getMethod("getService", String.class).invoke(null, "input");
        if (input == null) return false;
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]); var write = pipe[1];
             var bytes = new ByteArrayOutputStream()) {
            input.dumpAsync(write.getFileDescriptor(), new String[0]);
            write.close();
            StructPollfd poll = new StructPollfd();
            poll.fd = pipe[0].getFileDescriptor(); poll.events = (short) OsConstants.POLLIN;
            byte[] buffer = new byte[4096];
            long deadline = SystemClock.uptimeMillis() + 500;
            while (bytes.size() < 524288) {
                long left = deadline - SystemClock.uptimeMillis();
                if (left <= 0 || Os.poll(new StructPollfd[]{poll}, (int) left) == 0) return false;
                int count = stream.read(buffer, 0, Math.min(buffer.length, 524288 - bytes.size()));
                if (count < 0) return released(bytes.toString(StandardCharsets.UTF_8), true);
                bytes.write(buffer, 0, count);
            }
            return false;
        }
    }
    static boolean released(String inventory, boolean complete) {
        if (!complete || inventory.length() > 524288 || !inventory.contains("Input Dispatcher State:") ||
            !inventory.contains("Connections:") || !inventory.contains("Gesture Monitors")) return false;
        return !inventory.contains("[Gesture Monitor] swipe-up") &&
            !inventory.contains("recents_animation_input_consumer") &&
            !inventory.contains("Ioncher Quickstep");
    }
    private InputOwnershipProof() {}
}
