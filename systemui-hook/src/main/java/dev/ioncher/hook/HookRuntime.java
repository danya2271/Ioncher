package dev.ioncher.hook;

import java.lang.reflect.Method;
import java.lang.reflect.Constructor;

/** Small boundary between legacy Xposed callbacks and the modern interceptor API. */
interface HookRuntime {
    record Decision(boolean skipOriginal, Object value) {
        static final Decision PROCEED = new Decision(false, null);
        static Decision returned(Object value) { return new Decision(true, value); }
    }
    @FunctionalInterface interface Before {
        Decision invoke(Object receiver, Object[] args);
    }
    @FunctionalInterface interface After {
        void invoke(Object receiver, Object[] args);
    }
    void before(Method method, Before callback);
    void beforeConstructor(Constructor<?> constructor, Before callback);
    void afterSuccess(Method method, After callback);
}
