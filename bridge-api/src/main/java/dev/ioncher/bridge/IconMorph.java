package dev.ioncher.bridge;

/** Size-driven app/artwork blend and screen-space corners; no clocks or Android objects. */
public final class IconMorph {
    public static final float ICON_RADIUS_FRACTION = .22f;
    private final double full, icon, from, to, alpha, radius;
    private final boolean opening;
    public IconMorph(double full, double icon, double from, boolean opening, double alpha, double radius) {
        for (double v : new double[]{full, icon, from, alpha, radius})
            if (!Double.isFinite(v)) throw new IllegalArgumentException("Non-finite morph");
        if (full < 1 || icon < 1 || from < 1 || full > 32768 || icon > 32768 || from > 32768 ||
            alpha < 0 || alpha > 1 || radius < 0 || radius > 4096)
            throw new IllegalArgumentException("Invalid morph");
        this.full=full;this.icon=icon;this.from=from;this.opening=opening;
        this.to=opening?full:icon;this.alpha=alpha;this.radius=radius;
    }
    private static double unit(double v){return Math.max(0,Math.min(1,v));}
    private static double smooth(double v){double t=unit(v);return t*t*(3-2*t);}
    private double progress(double size){
        if (!Double.isFinite(size) || size < 1 || size > 32768)
            throw new IllegalArgumentException("Invalid morph size");
        return from==to?1:unit((size-from)/(to-from));
    }
    // The icon grows with the window only during this short, near-icon blend.
    private double coverage(double size){return smooth((size/icon-1)/1.4);}
    public float alpha(double size) {
        double p=progress(size), base=coverage(size), start=coverage(from);
        if(p==0)return (float)alpha;
        if(p==1)return opening?1:0;
        if(opening) {
            double blend=start<.999999?unit((base-start)/(1-start)):smooth(p/.18);
            return (float)(alpha+(1-alpha)*blend);
        }
        return (float)(alpha*(start>1e-6?Math.min(1,base/start):1-smooth(p)));
    }
    private double shape(double size) {
        double contraction=full==icon?1:unit((full-size)/(full-icon));
        double near=1-smooth((size/icon-1)/2.5);
        // Round into a card early, then approach the icon corner fraction near its size.
        return size*(.04+(ICON_RADIUS_FRACTION-.04)*near)*smooth(contraction/.18);
    }
    public float radius(double size) {
        double p=progress(size);
        if(p==0)return (float)radius;
        if(p==1)return opening?0:(float)Math.min(4096,icon*ICON_RADIUS_FRACTION);
        double anchored=shape(size)+(radius-shape(from))*(1-smooth(p));
        return (float)Math.max(0,Math.min(Math.min(4096,size/2),anchored));
    }
    public static float iconScale(float frameSize,float targetSize) {
        return Math.max(0,Math.min(frameSize,targetSize*2.4f));
    }
}
