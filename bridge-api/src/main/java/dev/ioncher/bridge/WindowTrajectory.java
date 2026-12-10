package dev.ioncher.bridge;

/** Shared numeric window trajectory. Android clocks, handles and transactions stay outside. */
public final class WindowTrajectory {
    public static final long CLOSE_MILLIS = 260, OPEN_MILLIS = 380;
    private final double[] state = new double[24], initial;
    private final boolean closing, carryVelocity;
    private double elapsed;
    private final IconMorph morph;
    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot) {
        rect(source); rect(icon);
        closing = !opening; carryVelocity = snapshot != null;
        float[] from = opening ? icon : source, to = opening ? source : icon;
        for (int i=0;i<8;i++) {
            state[i*3] = i<4 ? from[i] : i<6 ? (opening ? 0 : 1) :
                i==6 ? (opening ? Math.min(icon[2]-icon[0],icon[3]-icon[1])*IconMorph.ICON_RADIUS_FRACTION : 0) : 0;
            state[i*3+2] = i<4 ? to[i] : i<6 ? (opening ? 1 : 0) :
                i==6 ? (opening ? 0 : Math.min(icon[2]-icon[0],icon[3]-icon[1])*IconMorph.ICON_RADIUS_FRACTION) : 1;
        }
        if(snapshot!=null) {
            MotionSnapshot.validate(snapshot);
            for(int i=0;i<7;i++) { state[i*3]=snapshot[i*2];state[i*3+1]=snapshot[i*2+1]; }
        }
        if (!closing && snapshot != null) for (int i=0;i<state.length;i+=3) {
            double limit=2*Math.PI*5.2*(state[i+2]-state[i]);
            state[i+1]=Math.max(Math.min(0,limit),Math.min(Math.max(0,limit),state[i+1]));
        }
        double startSize=Math.min(state[6]-state[0],state[9]-state[3]);
        morph=new IconMorph(Math.min(source[2]-source[0],source[3]-source[1]),
            Math.min(icon[2]-icon[0],icon[3]-icon[1]),startSize,opening,state[12],state[18]);
        initial=state.clone();
        if(closing) for(int i=0;i<state.length;i+=3) {
            double limit=3*(initial[i+2]-initial[i])/(CLOSE_MILLIS/1000.0);
            initial[i+1]=Math.max(Math.min(0,limit),Math.min(Math.max(0,limit),initial[i+1]));
        }
    }
    private static void rect(float[] r) {
        if(r==null || r.length!=4)throw new IllegalArgumentException("Rectangle required");
        for(float v:r)if(!Float.isFinite(v)||Math.abs(v)>16384)throw new IllegalArgumentException("Invalid rectangle");
        if(r[2]-r[0]<1||r[3]-r[1]<1)throw new IllegalArgumentException("Empty rectangle");
    }
    public void step(double seconds) {
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("Invalid frame time");
        double dt=Math.min(10,seconds);elapsed+=dt;
        if(settled()){terminal();return;}
        if(closing)NativeMotion.quadraticFrame(initial,elapsed,CLOSE_MILLIS/1000.0,carryVelocity,state);
        else NativeMotion.springStep(state,dt,5.2);
        // The captured depth is also the backdrop opacity. Restart the curve, not its
        // value, when a new owner or direction takes over.
        state[15]=BackdropMotion.sample((float)initial[15],(float)state[17],elapsed,
            closing ? CLOSE_MILLIS : OPEN_MILLIS);
        state[16]=0;
    }
    public double value(int channel) { return state[channel*3]; }
    private double size() { return Math.min(value(2)-value(0),value(3)-value(1)); }
    public float alpha() { return morph.alpha(size()); }
    public float depth() { return (float)Math.max(0,Math.min(1,value(5))); }
    public float radius() { return morph.radius(size()); }
    public void inheritDepth(WindowTrajectory previous) {
        initial[15]=state[15]=previous.state[15];initial[16]=state[16]=0;
    }
    public double[] snapshot() {
        double[] pose=new double[14];
        for(int i=0;i<7;i++){pose[i*2]=state[i*3];pose[i*2+1]=state[i*3+1];}
        // Snapshots carry the rendered channels, not the unused temporal alpha/radius.
        double size=size();boolean width=value(2)-value(0)<=value(3)-value(1);
        double velocity=width?state[7]-state[1]:state[10]-state[4];
        double epsilon=.001;
        double a=morph.alpha(size),r=morph.radius(size);
        pose[8]=a;pose[12]=r;
        pose[9]=Math.max(-100000,Math.min(100000,(morph.alpha(Math.max(1,size+velocity*epsilon))-a)/epsilon));
        pose[13]=Math.max(-100000,Math.min(100000,(morph.radius(Math.max(1,size+velocity*epsilon))-r)/epsilon));
        return pose;
    }
    public void terminal() { for(int i=0;i<state.length;i+=3){state[i]=state[i+2];state[i+1]=0;} }
    public boolean settled() {
        return elapsed>=(closing?CLOSE_MILLIS:OPEN_MILLIS)/1000.0;
    }
}
