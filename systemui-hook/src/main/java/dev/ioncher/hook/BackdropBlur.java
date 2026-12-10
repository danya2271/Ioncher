package dev.ioncher.hook;

import android.graphics.Rect;
import android.view.SurfaceControl;
import java.lang.reflect.Method;

/** Reuse a fixed blur kernel; animate region opacity instead of its radius every frame. */
final class BackdropBlur {
    private final Method regions, radius;
    private final float[][] region;
    private final float strength;
    BackdropBlur(Rect bounds, float density, float strength) throws ReflectiveOperationException {
        this.strength = strength;
        Method supported;
        try { supported = SurfaceControlMethods.transaction("setBlurRegions", SurfaceControl.class, float[][].class); }
        catch (NoSuchMethodException unavailable) { supported = null; }
        regions = supported;
        radius = SurfaceControlMethods.transaction("setBackgroundBlurRadius", SurfaceControl.class, int.class);
        region = new float[][]{{Math.min(96, Math.round(26 * density)), 0,
            bounds.left, bounds.top, bounds.right, bounds.bottom, 0, 0, 0, 0}};
    }
    void apply(SurfaceControl.Transaction tx, SurfaceControl layer, float depth)
            throws ReflectiveOperationException {
        applyOpacity(tx, layer, dev.ioncher.bridge.NativeMotion.reveal(depth, 0, 1));
    }
    void applyOpacity(SurfaceControl.Transaction tx, SurfaceControl layer, float opacity)
            throws ReflectiveOperationException {
        if (strength == 0f) return; // No compositor blur request for an off profile.
        region[0][1] = Math.max(0f, Math.min(1f, opacity)) * strength;
        if (regions != null) regions.invoke(tx, layer, (Object) region);
        else radius.invoke(tx, layer, Math.round(region[0][0] * region[0][1]));
    }
}
