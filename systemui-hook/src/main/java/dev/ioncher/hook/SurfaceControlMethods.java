package dev.ioncher.hook;

import android.view.SurfaceControl;
import java.lang.reflect.Method;

/** Hidden SurfaceControl lookup shared by the SystemUI-only surface adapter. */
final class SurfaceControlMethods {
    private SurfaceControlMethods() {}

    static Method transaction(String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Class<?> type = SurfaceControl.Transaction.class;
        while (type != null) {
            try {
                Method method = type.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException missing) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchMethodException("SurfaceControl.Transaction." + name);
    }
}
