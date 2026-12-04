package dev.ioncher.hook;

import android.util.Log;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;

/** Legacy callbacks work on LSPosed 1.9.2 without modern libxposed classes. */
public final class LegacyIoncherModule implements IXposedHookLoadPackage {
    private final SystemUiHooks hooks = new SystemUiHooks(new HookRuntime() {
        @Override public void beforeConstructor(Constructor<?> constructor, Before callback) {
            XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    callback.invoke(null, param.args);
                }
            });
        }
        @Override public void before(Method method, Before callback) {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    Decision decision = callback.invoke(param.thisObject, param.args);
                    if (decision.skipOriginal()) param.setResult(decision.value());
                    // Otherwise let Xposed run the remaining callbacks and original method.
                }
            });
        }
        @Override public void afterSuccess(Method method, After callback) {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable()) callback.invoke(param.thisObject, param.args);
                }
            });
        }
    });

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        // Do not attach to secondary processes or packages added outside the recommended scope.
        if ((!dev.ioncher.bridge.Protocol.SYSTEM_UI_PACKAGE.equals(param.packageName) &&
             !dev.ioncher.bridge.Protocol.QUICKSTEP_PACKAGE.equals(param.packageName)) ||
            !param.packageName.equals(param.processName) || param.appInfo == null) return;
        try {
            hooks.install(param.packageName, param.appInfo.className, param.classLoader);
        } catch (Throwable error) {
            Log.e("IoncherHook", "Legacy entry unavailable; stock SystemUI retained", error);
        }
    }
}
