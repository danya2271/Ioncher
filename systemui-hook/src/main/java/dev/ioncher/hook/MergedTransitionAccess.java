package dev.ioncher.hook;

import android.os.IBinder;
import android.view.SurfaceControl;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Read only the exact Shell merge contract; ordinary merges may have no request handler. */
final class MergedTransitionAccess {
    final Method merged;
    private final Field token, finish;
    MergedTransitionAccess(Class<?> transitions) throws ReflectiveOperationException {
        Class<?> active = Class.forName(transitions.getName() + "$ActiveTransition", false,
            transitions.getClassLoader());
        merged = PrivateAccess.method(transitions, "onMerged", active, active);
        token = PrivateAccess.field(active, "mToken");
        finish = PrivateAccess.field(active, "mFinishT");
        if (merged.getReturnType() != void.class || token.getType() != IBinder.class ||
            finish.getType() != SurfaceControl.Transaction.class)
            throw new NoSuchMethodException("Unknown Shell merge lifecycle");
    }
    IBinder token(Object child) throws IllegalAccessException { return (IBinder) token.get(child); }
    SurfaceControl.Transaction finish(Object child) throws IllegalAccessException {
        return (SurfaceControl.Transaction) finish.get(child);
    }
}
