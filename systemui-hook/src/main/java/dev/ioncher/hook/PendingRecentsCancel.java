package dev.ioncher.hook;

import android.os.IBinder;
import android.os.IInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Shell-thread-only recovery for an owned request whose runner has not started yet. */
final class PendingRecentsCancel {
    private final Field controllers;
    private final Field listener;
    private final Method cancel;
    private final boolean reasonFirst;

    PendingRecentsCancel(Class<?> handler, Class<?> controller, Class<?> runner)
            throws ReflectiveOperationException {
        controllers = handler.getDeclaredField("mControllers");
        listener = controller.getDeclaredField("mListener");
        Method selected;
        boolean selectedReasonFirst;
        try {
            selected = controller.getDeclaredMethod("cancel", boolean.class, boolean.class,
                String.class);
            selectedReasonFirst = false;
        } catch (NoSuchMethodException sourceOrder) {
            selected = controller.getDeclaredMethod("cancel", String.class, boolean.class,
                boolean.class);
            selectedReasonFirst = true;
        }
        cancel = selected;
        reasonFirst = selectedReasonFirst;
        if (!List.class.isAssignableFrom(controllers.getType()) ||
            listener.getType() != runner || !IInterface.class.isAssignableFrom(runner) ||
            cancel.getReturnType() != void.class)
            throw new NoSuchMethodException("Unknown pending recents cancellation contract");
        controllers.setAccessible(true);
        listener.setAccessible(true);
        cancel.setAccessible(true);
    }

    boolean cancel(Object handler, IBinder ownedRunner) throws ReflectiveOperationException {
        if (ownedRunner == null) throw new IllegalArgumentException("Runner required");
        List<?> entries = (List<?>) controllers.get(handler);
        if (entries == null || entries.size() > 32)
            throw new IllegalStateException("Unbounded Shell recents controllers");
        Object owned = null;
        // Search completely before invoking: ambiguity must never cancel the stock controller.
        for (Object entry : entries) {
            IInterface candidate = (IInterface) listener.get(entry);
            if (candidate == null || candidate.asBinder() != ownedRunner) continue;
            if (owned != null) throw new IllegalStateException("Ambiguous owned recents controller");
            owned = entry;
        }
        if (owned == null) return false; // Shell already cleaned it, or start was skipped.
        if (reasonFirst) {
            cancel.invoke(owned, "Ioncher request cancelled", false /* toHome */, false /* screenshots */);
        } else {
            cancel.invoke(owned, false /* toHome */, false /* screenshots */, "Ioncher request cancelled");
        }
        return true;
    }
}
