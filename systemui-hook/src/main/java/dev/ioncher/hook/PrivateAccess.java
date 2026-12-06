package dev.ioncher.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Framework-private access stays inside the injected adapter. */
final class PrivateAccess {
    static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try { Field field = current.getDeclaredField(name); field.setAccessible(true); return field; }
            catch (NoSuchFieldException ignored) { /* Continue to superclass. */ }
        }
        throw new NoSuchFieldException(name);
    }
    static Object get(Object owner, String name) throws ReflectiveOperationException {
        return field(owner.getClass(), name).get(owner);
    }
    static Method method(Class<?> type, String name, Class<?>... args) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try { Method method = current.getDeclaredMethod(name, args); method.setAccessible(true); return method; }
            catch (NoSuchMethodException ignored) { /* Continue to superclass. */ }
        }
        throw new NoSuchMethodException(name);
    }
    private PrivateAccess() {}
}
