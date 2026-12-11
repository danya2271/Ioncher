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
    public static long settlementMillis(float remaining, float speed) {
        finite(remaining); finite(speed);
        if (remaining < 0 || remaining > 1 || speed < 0 || speed > 8)
            throw new IllegalArgumentException("Invalid settlement timing");
        if (loaded) {
            try { return nativeSettlementMillis(remaining, speed); }
            catch (LinkageError unavailable) { loaded = false; }
        }
        double duration = 160 + 100 * Math.sqrt(remaining);
        if (speed > .1) duration = Math.min(duration, 1800 * remaining / speed);
        return (long) Math.max(140, Math.min(260, duration));
    }
    private static native long nativeSettlementMillis(float remaining, float speed);
    public static float quadratic(float time) {
        finite(time);
        float t = Math.max(0, Math.min(1, time));
        return t * (2 - t);
    }
    public static void quadraticFrame(double[] initial, double seconds, double duration,
                                      boolean carryVelocity, double[] out) {
        if (initial == null || initial.length < 3 || initial.length > 24 || initial.length % 3 != 0 ||
            out == null || out.length != initial.length) throw new IllegalArgumentException("Invalid quadratic state");
        finite(seconds); finite(duration);
        if (seconds < 0 || duration < .1 || duration > 1) throw new IllegalArgumentException("Invalid quadratic sample");
        for (int i = 0; i < initial.length; i++) {
            finite(initial[i]);
            if (Math.abs(initial[i]) > (i % 3 == 1 ? 1000000 : 32768))
                throw new IllegalArgumentException("Invalid quadratic channel");
        }
        if (loaded) {
            try { nativeQuadraticFrame(initial, seconds, duration, carryVelocity, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        quadraticFrameJava(initial, seconds, duration, carryVelocity, out);
    }
    static void quadraticFrameJava(double[] initial, double seconds, double duration,
                                   boolean carryVelocity, double[] out) {
        double t = Math.max(0, Math.min(1, seconds / duration)), u = 1 - t;
        for (int i = 0; i < initial.length; i += 3) {
            double delta = initial[i + 2] - initial[i];
            double correction = carryVelocity ? initial[i + 1] * duration - 2 * delta : 0;
            out[i] = t == 1 ? initial[i + 2] : initial[i] + delta * t * (2 - t) + correction * t * u * u;
            out[i + 1] = t == 1 ? 0 : (2 * delta * u + correction * u * (1 - 3 * t)) / duration;
            out[i + 2] = initial[i + 2];
        }
    }
    private static native void nativeQuadraticFrame(double[] initial, double seconds, double duration,
                                                     boolean carryVelocity, double[] out);

    static void overlapFrame(double[] brake, double seconds, double duration, double[] frame) {
        if (loaded) {
            try { nativeOverlapFrame(brake, seconds, duration, frame); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        overlapFrameJava(brake, seconds, duration, frame);
    }
    static void overlapFrameJava(double[] brake, double seconds, double duration, double[] frame) {
        if (brake.length != frame.length || brake.length < 3 || brake.length > 27 || brake.length % 3 != 0 ||
            !Double.isFinite(seconds) || seconds < 0 || !Double.isFinite(duration) || duration < .016 || duration > .1)
            throw new IllegalArgumentException("Invalid motion overlap");
        for (int i = 0; i < frame.length; i++) {
            double limit = i % 3 == 1 ? 1000000 : 32768;
            if (!Double.isFinite(brake[i]) || !Double.isFinite(frame[i]) ||
                Math.abs(brake[i]) > limit || Math.abs(frame[i]) > limit)
                throw new IllegalArgumentException("Invalid overlap channel");
        }
        if (seconds >= duration) return;
        double t = seconds / duration, u = 1 - t;
        double weight = t*t*(3-2*t), slope = 6*t*u/duration;
        double travel = t*(3+t*(t-3)), speed = 3*u*u/duration;
        for (int i = 0; i < frame.length; i += 3) {
            double delta = brake[i+2] - brake[i];
            double from = brake[i] + delta*travel, toward = frame[i] - from;
            frame[i] = from + weight*toward;
            frame[i+1] = (1-weight)*delta*speed + weight*frame[i+1] + slope*toward;
        }
    }
    private static native void nativeOverlapFrame(double[] brake, double seconds, double duration, double[] frame);
    static void brakeFrame(double[] anchor, double seconds, double duration, double[] output) {
        if (loaded) {
            try { nativeBrakeFrame(anchor, seconds, duration, output); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        brakeFrameJava(anchor, seconds, duration, output);
    }
    static void brakeFrameJava(double[] anchor, double seconds, double duration, double[] output) {
        if (anchor == null || output == null || anchor.length < 3 || anchor.length > 27 ||
            anchor.length % 3 != 0 || output.length != anchor.length || !Double.isFinite(seconds) || seconds < 0 ||
            !Double.isFinite(duration) || duration < .016 || duration > .1)
            throw new IllegalArgumentException("Invalid motion brake");
        for (int i = 0; i < anchor.length; i++)
            if (!Double.isFinite(anchor[i]) || Math.abs(anchor[i]) > (i % 3 == 1 ? 1000000 : 32768))
                throw new IllegalArgumentException("Invalid brake channel");
        double u = 1 - Math.max(0, Math.min(1, seconds / duration));
        for (int i = 0; i < anchor.length; i += 3) {
            double delta = anchor[i+2] - anchor[i];
            output[i] = u == 0 ? anchor[i+2] : anchor[i] + delta * (1 - u*u*u);
            output[i+1] = 3 * delta * u*u / duration;
            output[i+2] = anchor[i+2];
        }
    }
    private static native void nativeBrakeFrame(double[] anchor, double seconds, double duration, double[] output);
    /** Triples {value, velocity, target}. Keep value/velocity when changing direction. */
    public static void springStep(double[] state, double seconds, double frequency) {
        if (state == null || state.length < 3 || state.length > 24 || state.length % 3 != 0)
            throw new IllegalArgumentException("Invalid spring state");
        finite(seconds); finite(frequency);
        if (seconds < 0 || seconds > 10 || frequency < 1 || frequency > 12)
            throw new IllegalArgumentException("Invalid spring sample");
        for (int i = 0; i < state.length; i++) {
            finite(state[i]);
            if (Math.abs(state[i]) > (i % 3 == 1 ? 1000000 : 32768))
                throw new IllegalArgumentException("Invalid spring channel");
        }
        if (loaded) {
            try { nativeSpringStep(state, seconds, frequency); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        springStepJava(state, seconds, frequency);
    }
    static void springStepJava(double[] state, double seconds, double frequency) {
        if (seconds == 0) return;
        double omega = 2 * Math.PI * frequency, decay = Math.exp(-omega * seconds);
        for (int i = 0; i < state.length; i += 3) {
            double x = state[i] - state[i + 2], b = state[i + 1] + omega * x;
            state[i] = state[i + 2] + (x + b * seconds) * decay;
            state[i + 1] = (state[i + 1] - omega * b * seconds) * decay;
            if (Math.abs(state[i] - state[i + 2]) < .001 && Math.abs(state[i + 1]) < .001 * omega) {
                state[i] = state[i + 2]; state[i + 1] = 0;
            }
        }
    }
    private static native void nativeSpringStep(double[] state, double seconds, double frequency);
    private static void requireArray(float[] values, int length) {
        if (values == null || values.length != length) throw new IllegalArgumentException("Invalid motion array");
    }
    private static void requireArray(double[] values, int length) {
        if (values == null || values.length != length) throw new IllegalArgumentException("Invalid motion array");
    }
    /** Spec: full size, icon size, initial size, opening(0/1), initial alpha, initial radius. */
    public static void iconMorph(double[] spec, double size, double[] out) {
        requireArray(spec, 6); requireArray(out, 2);
        for (double v : spec) finite(v);
        finite(size);
        if (spec[0] < 1 || spec[0] > 32768 || spec[1] < 1 || spec[1] > 32768 ||
            spec[2] < 1 || spec[2] > 32768 || (spec[3] != 0 && spec[3] != 1) ||
            spec[4] < 0 || spec[4] > 1 || spec[5] < 0 || spec[5] > 4096 || size < 1 || size > 32768)
            throw new IllegalArgumentException("Invalid icon morph");
        if (loaded) {
            try { nativeIconMorph(spec, size, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        iconMorphJava(spec, size, out);
    }
    private static double unit(double v) { return Math.max(0, Math.min(1, v)); }
    private static double smooth(double v) { double t = unit(v); return t*t*(3-2*t); }
    private static double morphShape(double[] s, double size) {
        double contraction = s[0] == s[1] ? 1 : unit((s[0]-size)/(s[0]-s[1]));
        double near = 1-smooth((size/s[1]-1)/2.5);
        return size*(.04+(IconMorph.ICON_RADIUS_FRACTION-.04)*near)*smooth(contraction/.18);
    }
    static void iconMorphJava(double[] s, double size, double[] out) {
        boolean opening = s[3] == 1;
        double to = opening ? s[0] : s[1], p = s[2] == to ? 1 : unit((size-s[2])/(to-s[2]));
        if (p == 0) { out[0]=s[4]; out[1]=s[5]; return; }
        if (p == 1) { out[0]=opening?1:0; out[1]=opening?0:Math.min(4096,s[1]*IconMorph.ICON_RADIUS_FRACTION); return; }
        double base=smooth((size/s[1]-1)/1.4), start=smooth((s[2]/s[1]-1)/1.4);
        if (opening) {
            double blend=start<.999999?unit((base-start)/(1-start)):smooth(p/.18);
            out[0]=s[4]+(1-s[4])*blend;
        } else out[0]=s[4]*(start>1e-6?Math.min(1,base/start):1-smooth(p));
        double anchored=morphShape(s,size)+(s[5]-morphShape(s,s[2]))*(1-smooth(p));
        out[1]=Math.max(0,Math.min(Math.min(4096,size/2),anchored));
    }
    /** Caller-owned state: strength, inherited strength, initial remaining size/depth, previous destination, layer. */
    public static void backdropFrame(double[] state, int destination, float depth, float size, float icon,
                                     boolean window, boolean opening, boolean joined) {
        requireArray(state, 5);
        for (double v : state) finite(v);
        finite(depth); finite(size); finite(icon);
        if (destination < 0 || destination > 3 || depth < 0 || depth > 1 ||
            size < 1 || size > 32768 || icon < 1 || icon > 32768 ||
            state[0] < 0 || state[0] > 1 || state[1] < 0 || state[1] > 1 || state[2] < 0 || state[2] > (state[3] == 1 ? 32768 : 1) ||
            state[3] < -1 || state[3] > 3 || Math.floor(state[3]) != state[3] || (state[4] != -1 && state[4] != 1))
            throw new IllegalArgumentException("Invalid backdrop input/state");
        if (loaded) {
            try { nativeBackdropFrame(state, destination, depth, size, icon, window, opening, joined); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        backdropFrameJava(state, destination, depth, size, icon, window, opening, joined);
    }
    static void backdropFrameJava(double[] s, int destination, float depth, float size, float icon,
                                  boolean window, boolean opening, boolean joined) {
        boolean home=window?!opening:destination==1;
        double remainingSize=Math.max(0,(double)size-icon), strength=window?depth:smooth(depth/(double).15f);
        if (home) {
            if (s[3]!=1) { s[1]=s[3]<0?strength:s[0]; s[2]=remainingSize; }
            double remaining=s[2]>0?unit(remainingSize/s[2]):0;
            s[0]=s[1]*Math.sqrt(remaining); s[3]=1;
        } else if (window && opening) {
            if (s[3]!=3) { s[1]=s[3]<0?depth:s[0]; s[2]=depth; }
            double progress=s[2]<1?unit((depth-s[2])/(1-s[2])):1;
            s[0]=s[1]+(1-s[1])*progress; s[3]=3;
        } else if (destination==0) {
            if (s[3]!=0) { s[1]=s[3]<0?0:s[0]; s[2]=s[3]<0?0:depth; }
            double progress=s[2]<1?unit((depth-s[2])/(1-s[2])):0;
            s[0]=s[1]+(1-s[1])*smooth(progress/(double).15f); s[3]=0;
        } else { s[0]=strength; s[3]=destination; }
        s[4]=(destination==2 || destination==3) && !joined?-1:1;
    }
    private static native void nativeIconMorph(double[] spec, double size, double[] out);
    private static native void nativeBackdropFrame(double[] state, int destination, float depth, float size,
                                                    float icon, boolean window, boolean opening, boolean joined);
    private static final long MAX_TIME = 9007199254740991L;
    private static void gestureState(double[] state) {
        requireArray(state, 15);
        for (double value : state) finite(value);
        if ((state[10] != 0 && state[10] != 1) || (state[11] != 0 && state[11] != 1) ||
            state[6] < 0 || state[6] > MAX_TIME || state[7] < 0 || state[7] > state[6] ||
            state[12] < 0 || state[12] > 1 || Math.abs(state[13]) > 8 || Math.abs(state[14]) > 1 ||
            (state[10] == 1 && (state[8] <= 0 || state[8] > 32768 || state[9] <= 0 || state[9] > 32768)))
            throw new IllegalArgumentException("Invalid gesture state");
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
    public static float bezier(float time, float x1, float y1, float x2, float y2) {
        finite(time); finite(x1); finite(y1); finite(x2); finite(y2);
        if (x1 < 0 || x1 > 1 || y1 < 0 || y1 > 1 || x2 < 0 || x2 > 1 || y2 < 0 || y2 > 1)
            throw new IllegalArgumentException("Invalid Bezier controls");
        if (loaded) {
            try { return nativeBezier(time, x1, y1, x2, y2); }
            catch (LinkageError unavailable) { loaded = false; }
        }
        return bezierJava(time, x1, y1, x2, y2);
    }
    static float bezierJava(float time, float x1, float y1, float x2, float y2) {
        float x = Math.max(0, Math.min(1, time));
        if (x == 0 || x == 1) return x;
        double lo = 0, hi = 1;
        for (int i = 0; i < 24; i++) {
            double t = (lo + hi) / 2;
            if (cubic(t, x1, x2) < x) lo = t; else hi = t;
        }
        return (float) cubic((lo + hi) / 2, y1, y2);
    }
    public static float reveal(float value, float start, float end) {
        finite(value); finite(start); finite(end);
        if (end <= start) throw new IllegalArgumentException("Invalid reveal interval");
        if (loaded) {
            try { return nativeReveal(value, start, end); }
            catch (LinkageError unavailable) { loaded = false; }
        }
        float t = Math.max(0, Math.min(1, (value - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
    public static void between(float[] values, float progress, boolean arc, float[] out) {
        requireArray(values, 8); requireArray(out, 4); finite(progress);
        rectangle(values[0], values[1], values[2], values[3]);
        rectangle(values[4], values[5], values[6], values[7]);
        if (loaded) {
            try { nativeBetween(values, progress, arc, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        betweenJava(values, progress, arc, out);
    }
    static void betweenJava(float[] values, float progress, boolean arc, float[] out) {
        float p = Math.max(0, Math.min(1, progress));
        float offset = arc ? (values[5] - values[1]) * -.12f * 4f * p * (1 - p) : 0;
        if (p == 0 || p == 1) {
            System.arraycopy(values, p == 0 ? 0 : 4, out, 0, 4);
            return;
        }
        for (int i = 0; i < 4; i++)
            out[i] = values[i] + (values[i + 4] - values[i]) * p + (i % 2 == 1 ? offset : 0);
    }
    public static void overview(float[] values, float[] out) {
        requireArray(values, 8); requireArray(out, 4);
        rectangle(values[0], values[1], values[2], values[3]);
        rectangle(values[4], values[5], values[6], values[7]);
        if (loaded) {
            try { nativeOverview(values, out); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        overviewJava(values, out);
    }
    static void overviewJava(float[] v, float[] out) {
        double scale = Math.min((v[2] - v[0]) * .76 / (v[6] - v[4]),
            (v[3] - v[1]) * .68 / (v[7] - v[5]));
        double x = (v[0] + v[2]) * .5, y = v[1] + (v[3] - v[1]) * .48;
        double w = (v[6] - v[4]) * scale, h = (v[7] - v[5]) * scale;
        out[0] = (float) (x - w / 2); out[1] = (float) (y - h / 2);
        out[2] = (float) (x + w / 2); out[3] = (float) (y + h / 2);
    }
    public static void recentsFrame(float[] geometry, int count, float progress, int destination,
                                    int selected, float horizontal, float startDepth, float startPanel,
                                    float[] out) {
        if (geometry == null || count < 1 || count > 32 || geometry.length != count * 12 ||
            out == null || out.length != count * 6 + 2 || destination < 0 || destination > 3 ||
            selected < 0 || selected >= count) throw new IllegalArgumentException("Invalid recents buffers");
        finite(progress); finite(horizontal); finite(startDepth); finite(startPanel);
        if (horizontal < -1 || horizontal > 1 || startDepth < 0 || startDepth > 1 ||
            startPanel < 0 || startPanel > 1) throw new IllegalArgumentException("Invalid recents state");
        for (int i = 0; i < geometry.length; i += 4)
            rectangle(geometry[i], geometry[i + 1], geometry[i + 2], geometry[i + 3]);
        if (loaded) {
            try {
                nativeRecentsFrame(geometry, count, progress, destination, selected,
                    horizontal, startDepth, startPanel, out);
                return;
            } catch (LinkageError unavailable) { loaded = false; }
        }
        recentsFrameJava(geometry, count, progress, destination, selected,
            horizontal, startDepth, startPanel, out);
    }
    static void recentsFrameJava(float[] g, int count, float progress, int destination, int selected,
                                 float horizontal, float startDepth, float startPanel, float[] out) {
        float p = Math.max(0, Math.min(1, progress));
        boolean dragging = destination == 0;
        float end = destination == 2 ? 1 : 0;
        float depth = dragging ? p : startDepth + (end - startDepth) * p;
        float panel = dragging ? p : startPanel + (end - startPanel) * p;
        for (int i = 0; i < count; i++) {
            int k = i * 12, o = i * 6;
            float l, t, r, b;
            if (dragging) {
                float scale = 1 - .65f * p, h = g[k + 3] - g[k + 1];
                float bottom = g[k + 3] - h * .55f * p;
                float centerX = (g[k] + g[k + 2]) * .5f + horizontal * h * .35f;
                float w = (g[k + 2] - g[k]) * scale;
                l = centerX - w * .5f; r = centerX + w * .5f; b = bottom; t = bottom - h * scale;
                if (i != selected) {
                    int primary = selected * 12;
                    float offset = (g[k + 8] + g[k + 10] - g[primary + 8] - g[primary + 10]) * .5f;
                    l += offset; r += offset;
                }
            } else {
                boolean freeze = destination == 3 && i != selected;
                int endpoint = p == 1 && !freeze ? k + 8 : k + 4;
                l = p == 0 || p == 1 || freeze ? g[endpoint] : g[k + 4] + (g[k + 8] - g[k + 4]) * p;
                t = p == 0 || p == 1 || freeze ? g[endpoint + 1] : g[k + 5] + (g[k + 9] - g[k + 5]) * p;
                r = p == 0 || p == 1 || freeze ? g[endpoint + 2] : g[k + 6] + (g[k + 10] - g[k + 6]) * p;
                b = p == 0 || p == 1 || freeze ? g[endpoint + 3] : g[k + 7] + (g[k + 11] - g[k + 7]) * p;
            }
            float alpha = dragging && i != selected ? reveal(p, .15, .5) :
                destination == 1 ? 1 - reveal(p, .65, .97) :
                destination == 3 && i != selected ? 1 - p : 1;
            out[o] = l; out[o + 1] = t; out[o + 2] = r; out[o + 3] = b;
            out[o + 4] = alpha;
            out[o + 5] = Math.max(0, Math.min(4096, Math.min(r - l, b - t) *
                (destination == 1 ? .045f + .175f * p : .045f * depth)));
        }
        out[count * 6] = depth; out[count * 6 + 1] = panel;
    }
    public static void gestureBegin(double[] state, float x, float y, long time, float height, float slop) {
        requireArray(state, 15); finite(x); finite(y); finite(height); finite(slop);
        if (time < 0 || time > MAX_TIME || height <= 0 || height > 32768 || slop <= 0 || slop > 32768 ||
            Math.abs(x) > 32768 || Math.abs(y) > 32768) throw new IllegalArgumentException("Invalid gesture geometry");
        if (loaded) {
            try { nativeGestureBegin(state, x, y, time, height, slop); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        gestureBeginJava(state, x, y, time, height, slop);
    }
    static void gestureBeginJava(double[] s, float x, float y, long time, float height, float slop) {
        java.util.Arrays.fill(s, 0);
        s[0] = x; s[1] = y; s[2] = y; s[6] = time; s[7] = time;
        s[8] = height; s[9] = slop; s[10] = 1;
    }
    public static void gestureMove(double[] state, float x, float y, long time) {
        gestureState(state); finite(x); finite(y);
        if (time < 0 || time > MAX_TIME || Math.abs(x) > 32768 || Math.abs(y) > 32768)
            throw new IllegalArgumentException("Invalid gesture sample");
        if (loaded) {
            try { nativeGestureMove(state, x, y, time); return; }
            catch (LinkageError unavailable) { loaded = false; }
        }
        gestureMoveJava(state, x, y, time);
    }
    static void gestureMoveJava(double[] s, float x, float y, long time) {
        if (s[10] == 0 || time < s[6]) return;
        s[3] = s[1] - y; s[4] = (x - s[0]) / s[8];
        double dt = time - s[6];
        if (dt > 0) {
            double sample = (s[2] - y) * 1000 / dt / s[8];
            double weight = 1 - Math.exp(-dt / 24);
            s[5] += (sample - s[5]) * weight;
        }
        if (dt > 0 && Math.abs((s[2] - y) * 1000 / dt / s[8]) > .32) s[7] = time;
        s[2] = y; s[6] = time;
        if (s[11] == 0 && s[3] > s[9] && s[3] > Math.abs(x - s[0]) * 1.3) s[11] = 1;
        publishGesture(s);
    }
    private static void publishGesture(double[] s) {
        s[12] = Math.max(0, Math.min(1, (s[3] - s[9]) / (s[8] * .55)));
        s[13] = Math.max(-8, Math.min(8, s[5] / .55));
        s[14] = Math.max(-1, Math.min(1, s[4]));
    }
    public static int gestureEnd(double[] state, float x, float y, long time, boolean cancelled) {
        gestureState(state); finite(x); finite(y);
        if (time < 0 || time > MAX_TIME || Math.abs(x) > 32768 || Math.abs(y) > 32768)
            throw new IllegalArgumentException("Invalid gesture terminal");
        if (loaded) {
            try { return nativeGestureEnd(state, x, y, time, cancelled); }
            catch (LinkageError unavailable) { loaded = false; }
        }
        return gestureEndJava(state, x, y, time, cancelled);
    }
    static int gestureEndJava(double[] s, float x, float y, long time, boolean cancelled) {
        if (s[10] == 0) return 3;
        if (time < s[6]) { s[10] = 0; return 3; }
        gestureMoveJava(s, x, y, time); s[10] = 0;
        if (cancelled || s[11] == 0 || s[12] < .04 || s[5] < -.35) return 3;
        if (s[12] >= .10 && Math.abs(s[5]) <= .32 &&
            (time - s[7] >= 90 || (s[12] >= .22 && Math.abs(s[5]) <= .22))) return 2;
        if (s[12] >= .16 || s[5] > .45) return 1;
        return 3;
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
    private static native float nativeBezier(float time, float x1, float y1, float x2, float y2);
    private static native float nativeReveal(float value, float start, float end);
    private static native void nativeBetween(float[] values, float progress, boolean arc, float[] output);
    private static native void nativeOverview(float[] values, float[] output);
    private static native void nativeRecentsFrame(float[] geometry, int count, float progress, int destination,
        int selected, float horizontal, float startDepth, float startPanel, float[] output);
    private static native void nativeGestureBegin(double[] state, float x, float y, long time, float height, float slop);
    private static native void nativeGestureMove(double[] state, float x, float y, long time);
    private static native int nativeGestureEnd(double[] state, float x, float y, long time, boolean cancelled);
}
