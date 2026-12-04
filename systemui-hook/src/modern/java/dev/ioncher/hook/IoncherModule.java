package dev.ioncher.hook;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;

/** Entry point only packaged in the modern libxposed API 101 flavor. */
public final class IoncherModule extends XposedModule {
    private final SystemUiHooks hooks = new SystemUiHooks(new HookRuntime() {
        @Override public void beforeConstructor(Constructor<?> constructor, Before callback) {
            hook(constructor).intercept(chain -> {
                Object[] args = chain.getArgs().toArray();
                callback.invoke(null, args);
                return chain.proceed(args);
            });
        }
        @Override public void before(Method method, Before callback) {
            hook(method).intercept(chain -> {
                Object[] args = chain.getArgs().toArray();
                Decision decision = callback.invoke(chain.getThisObject(), args);
                // Keep the original call outside module exception handlers; never retry it.
                return decision.skipOriginal() ? decision.value() : chain.proceed(args);
            });
        }
        @Override public void afterSuccess(Method method, After callback) {
            hook(method).intercept(chain -> {
                Object result = chain.proceed();
                callback.invoke(chain.getThisObject(), chain.getArgs().toArray());
                return result;
            });
        }
    });

    @Override public void onPackageReady(PackageReadyParam param) {
        hooks.install(param.getPackageName(), param.getApplicationInfo().className,
            param.getClassLoader());
    }
}
