package dev.ioncher.hook;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.enums.StringMatchType;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

/** Only recognizes the narrow default-handler contract; ambiguity disables the adapter. */
final class HookDiscovery {
    private static final String DEFAULT = "com.android.wm.shell.transition.DefaultTransitionHandler";
    private static final String[] PARAMS = {
        "android.os.IBinder", "android.window.TransitionInfo",
        "android.view.SurfaceControl$Transaction", "android.view.SurfaceControl$Transaction",
        "com.android.wm.shell.transition.Transitions$TransitionFinishCallback"
    };
    private static final String[] PARAMS_17 = {
        "android.os.IBinder", "android.window.TransitionInfo",
        "com.android.wm.shell.transition.TransitionDispatchState",
        "android.view.SurfaceControl$Transaction", "android.view.SurfaceControl$Transaction",
        "com.android.wm.shell.transition.Transitions$TransitionFinishCallback"
    };
    static List<Method> discover(Context context, ClassLoader loader) throws Exception {
        List<String> paths = new ArrayList<>();
        paths.add(context.getApplicationInfo().sourceDir);
        if (context.getApplicationInfo().splitSourceDirs != null)
            paths.addAll(List.of(context.getApplicationInfo().splitSourceDirs));
        String fingerprint = fingerprint(paths);
        SharedPreferences cache = context.createDeviceProtectedStorageContext()
            .getSharedPreferences("ioncher-discovery-v1", Context.MODE_PRIVATE);
        if (fingerprint.equals(cache.getString("fingerprint", null))) {
            List<Method> methods = named(loader, cache.getString("class", ""), cache.getString("method", ""));
            if (!methods.isEmpty()) return methods;
        }
        List<Method> direct = named(loader, DEFAULT, "startAnimation");
        if (!direct.isEmpty()) { remember(cache, fingerprint, direct.get(0)); return direct; }
        System.loadLibrary("dexkit");
        LinkedHashSet<Method> matches = new LinkedHashSet<>();
        for (String path : paths) {
            try (DexKitBridge dex = DexKitBridge.create(path)) {
                dex.setThreadNum(1);
                for (String[] signature : List.of(PARAMS, PARAMS_17)) {
                    var candidates = dex.findMethod(FindMethod.create().matcher(
                        MethodMatcher.create().returnType("boolean")
                            .paramTypes(signature)
                            .usingStrings(List.of("start default transition animation"), StringMatchType.Contains)));
                    for (var candidate : candidates) {
                        Method method = candidate.getMethodInstance(loader);
                        if (valid(method)) matches.add(method);
                    }
                }
            }
        }
        if (matches.isEmpty()) return List.of();
        Method result = matches.iterator().next();
        for (Method method : matches)
            if (method.getDeclaringClass() != result.getDeclaringClass()) return List.of();
        remember(cache, fingerprint, result);
        return new ArrayList<>(matches);
    }
    private static List<Method> named(ClassLoader loader, String className, String methodName) {
        List<Method> result = new ArrayList<>();
        try {
            Class<?> type = Class.forName(className, false, loader);
            for (Method method : type.getDeclaredMethods())
                if (method.getName().equals(methodName) && valid(method)) result.add(method);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Known layout absent: attempt bounded DexKit search next.
        }
        return result;
    }
    static boolean valid(Method method) {
        if (method.getReturnType() != boolean.class || Modifier.isStatic(method.getModifiers())) return false;
        String[] expected = method.getParameterCount() == PARAMS_17.length ? PARAMS_17 : PARAMS;
        if (method.getParameterCount() != expected.length) return false;
        Class<?>[] params = method.getParameterTypes();
        for (int i = 0; i < params.length; i++)
            if (!params[i].getName().equals(expected[i])) return false;
        return implementsHandler(method.getDeclaringClass());
    }
    private static boolean implementsHandler(Class<?> type) {
        if (type == null) return false;
        if (type.getName().equals("com.android.wm.shell.transition.Transitions$TransitionHandler"))
            return true;
        for (Class<?> implemented : type.getInterfaces())
            if (implementsHandler(implemented)) return true;
        return implementsHandler(type.getSuperclass());
    }
    private static void remember(SharedPreferences cache, String fingerprint, Method method) {
        cache.edit().putString("fingerprint", fingerprint)
            .putString("class", method.getDeclaringClass().getName())
            .putString("method", method.getName()).apply();
    }
    private static String fingerprint(List<String> paths) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((Build.FINGERPRINT + ":" + Build.VERSION.SDK_INT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] buffer = new byte[65536];
        for (String path : paths) {
            digest.update(path.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try (InputStream in = Files.newInputStream(Path.of(path))) {
                int length;
                while ((length = in.read(buffer)) != -1) digest.update(buffer, 0, length);
            }
        }
        // HexFormat is not available on all supported Android releases.
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }
    private HookDiscovery() {}
}
