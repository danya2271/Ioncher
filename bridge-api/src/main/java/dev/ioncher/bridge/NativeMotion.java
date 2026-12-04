package dev.ioncher.bridge;

/** Host-testable C++ geometry; no framework handles, private pointers, or Binder transactions. */
public final class NativeMotion {
    private static volatile boolean loaded;
    static {
        try { System.loadLibrary("ioncher"); loaded = true; }
        catch (LinkageError unavailable) { loaded = false; }
    }
    private NativeMotion() {}
    public static boolean available() { return loaded; }
    private static void requireArray(float[] values, int length) {
        if (values == null || values.length != length) throw new IllegalArgumentException("Invalid motion array");
    }
    private static void finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite motion input");
    }
    private static void rectangle(float left, float top, float right, float bottom) {
        finite(left); finite(top); finite(right); finite(bottom);
        if (left < -32768 || top < -32768 || right > 32768 || bottom > 32768 ||
            right <= left || bottom <= top) throw new IllegalArgumentException("Invalid motion rectangle");
    }
    public static void window(float[] values, boolean opening, double time, float[] out) {
        requireArray(values, 8); requireArray(out, 7); finite(time);
        rectangle(values[0], values[1], values[2], values[3]);
        rectangle(values[4], values[5], values[6], values[7]);
        if (loaded) {
            try { nativeWindow(values, opening, time, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        windowJava(values, opening, time, out);
    }
    // Package-private reference calculations also let device tests compare both backends.
    // The public entry points validate inputs before dispatching to either backend.
    static void windowJava(float[] values, boolean opening, double time, float[] out) {
        double p = opening ? curve(time) : 1 - curve(1 - Math.max(0, Math.min(1, time)));
        double left = values[opening ? 4 : 0], top = values[opening ? 5 : 1];
        double right = values[opening ? 6 : 2], bottom = values[opening ? 7 : 3];
        double targetLeft = values[opening ? 0 : 4], targetTop = values[opening ? 1 : 5];
        double targetRight = values[opening ? 2 : 6], targetBottom = values[opening ? 3 : 7];
        out[0] = (float) (left + (targetLeft - left) * p); out[1] = (float) (top + (targetTop - top) * p);
        out[2] = (float) (right + (targetRight - right) * p); out[3] = (float) (bottom + (targetBottom - bottom) * p);
        out[4] = opening ? reveal(p, 0, .12) : 1 - reveal(p, .65, .97);
        out[5] = (float) (opening ? p : 1 - p);
        out[6] = (float) (Math.min(out[2] - out[0], out[3] - out[1]) * .22 * (opening ? 1 - p : p));
    }
    public static void pose(float width, float height, float left, float top,
                            float right, float bottom, float[] out) {
        requireArray(out, 7); finite(width); finite(height); rectangle(left, top, right, bottom);
        if (width < 1 || height < 1 || width > 32768 || height > 32768)
            throw new IllegalArgumentException("Invalid source dimensions");
        if (loaded) {
            try { nativePose(width, height, left, top, right, bottom, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        poseJava(width, height, left, top, right, bottom, out);
    }
    static void poseJava(float width, float height, float left, float top,
                         float right, float bottom, float[] out) {
        float scale = Math.max((right - left) / width, (bottom - top) / height);
        float w = Math.min(width, (right - left) / scale);
        float h = Math.min(height, (bottom - top) / scale);
        float x = (width - w) / 2, y = (height - h) / 2;
        out[0] = scale; out[1] = left - x * scale; out[2] = top - y * scale;
        out[3] = x; out[4] = y; out[5] = x + w; out[6] = y + h;
    }
    public static void rect(float[] values, float progress, boolean finger, float horizontal, float[] out) {
        requireArray(values, 8); requireArray(out, 4); finite(progress); finite(horizontal);
        rectangle(values[0], values[1], values[2], values[3]);
        if (!finger) rectangle(values[4], values[5], values[6], values[7]);
        if (loaded) {
            try { nativeRect(values, progress, finger, horizontal, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        rectJava(values, progress, finger, horizontal, out);
    }
    static void rectJava(float[] values, float progress, boolean finger, float horizontal, float[] out) {
        float p = Math.max(0, Math.min(1, progress));
        if (finger) {
            float width = values[2] - values[0], height = values[3] - values[1];
            float scale = 1 - .65f * p, bottom = values[3] - height * .55f * p;
            float centerX = (values[0] + values[2]) * .5f + Math.max(-1, Math.min(1, horizontal)) * height * .35f;
            out[0] = centerX - width * scale * .5f; out[2] = centerX + width * scale * .5f;
            out[3] = bottom; out[1] = bottom - height * scale;
        } else for (int i = 0; i < 4; i++) out[i] = values[i] + (values[i + 4] - values[i]) * p;
    }
    public static float settle(float time, float speed) {
        finite(time); finite(speed);
        if (loaded) {
            try { return nativeSettle(time, speed); }
            catch (LinkageError unavailable) { loaded = false; }
        }
        return settleJava(time, speed);
    }
    static float settleJava(float time, float speed) {
        float t = Math.max(0, Math.min(1, time)), s = Math.max(0, Math.min(3, speed));
        return Math.max(0, Math.min(1, (s - 2) * t * t * t + (3 - 2 * s) * t * t + s * t));
    }
    private static double curve(double time) {
        double x = Math.max(0, Math.min(1, time));
        if (x == 0 || x == 1) return x;
        double lo = 0, hi = 1;
        for (int i = 0; i < 24; i++) { double t = (lo + hi) / 2;
            if (cubic(t, .22, .12) < x) lo = t; else hi = t; }
        return cubic((lo + hi) / 2, 0, 1);
    }
    private static double cubic(double t, double a, double b) {
        double u = 1 - t; return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t;
    }
    private static float reveal(double p, double start, double end) {
        float t = (float) Math.max(0, Math.min(1, (p - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
    private static native void nativeWindow(float[] sourceAndIcon, boolean opening, double time, float[] output);
    private static native void nativePose(float width, float height, float left, float top,
                                          float right, float bottom, float[] output);
    private static native void nativeRect(float[] fromAndTo, float progress, boolean finger,
                                         float horizontal, float[] output);
    private static native float nativeSettle(float time, float initialSpeed);
}
