package dev.ioncher.bridge;

/** Shared numeric window trajectory. Android clocks, handles and transactions stay outside. */
public final class WindowTrajectory {
    public static final long CLOSE_MILLIS = 260, OPEN_MILLIS = 380;
    private final double[] state = new double[24], initial;
    private final boolean closing, carryVelocity;
    private double elapsed;
    public WindowTrajectory(float[] source, float[] icon, boolean opening, double[] snapshot) {
        rect(source); rect(icon);
        closing = !opening; carryVelocity = snapshot != null;
        float[] from = opening ? icon : source, to = opening ? source : icon;
        for (int i=0;i<8;i++) {
            state[i*3] = i<4 ? from[i] : i<6 ? (opening ? 0 : 1) :
                i==6 ? (opening ? Math.min(icon[2]-icon[0],icon[3]-icon[1])*.22 : 0) : 0;
            state[i*3+2] = i<4 ? to[i] : i<6 ? (opening ? 1 : 0) :
                i==6 ? (opening ? 0 : Math.min(icon[2]-icon[0],icon[3]-icon[1])*.22) : 1;
        }
        if(snapshot!=null) {
            MotionSnapshot.validate(snapshot);
            for(int i=0;i<7;i++) { state[i*3]=snapshot[i*2];state[i*3+1]=snapshot[i*2+1]; }
            // Snapshot alpha is visible alpha; convert to the reversible short reveal clock.
            double a=snapshot[8];
            if(a>0 && a<1) {
                double lo=0,hi=1;
                for(int i=0;i<32;i++){double t=(lo+hi)/2;if(t*t*(3-2*t)<a)lo=t;else hi=t;}
                double t=(lo+hi)/2;
                state[12]=.18*t;state[13]=Math.max(-100000,Math.min(100000,snapshot[9]*.18/(6*t*(1-t))));
            } else state[13]=0;
        }
        if (!closing && snapshot != null) for (int i=0;i<state.length;i+=3) {
            double limit=2*Math.PI*5.2*(state[i+2]-state[i]);
            state[i+1]=Math.max(Math.min(0,limit),Math.min(Math.max(0,limit),state[i+1]));
        }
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
        if(closing)NativeMotion.quadraticFrame(initial,elapsed,CLOSE_MILLIS/1000.0,carryVelocity,state);
        else {NativeMotion.springStep(state,dt,5.2);if(elapsed>=OPEN_MILLIS/1000.0)terminal();}
    }
    public double value(int channel) { return state[channel*3]; }
    public float alpha() { return NativeMotion.reveal((float)Math.max(0,Math.min(1,value(4))),0,.18f); }
    public float depth() { return (float)Math.max(0,Math.min(1,value(5))); }
    public float radius() { return (float)Math.max(0,Math.min(4096,value(6))); }
    public void inheritDepth(WindowTrajectory previous) {
        state[15]=previous.state[15];state[16]=previous.state[16];initial[15]=state[15];initial[16]=state[16];
    }
    public double[] snapshot() {
        double[] pose=new double[14];
        for(int i=0;i<7;i++){pose[i*2]=state[i*3];pose[i*2+1]=state[i*3+1];}
        double t=Math.max(0,Math.min(1,value(4)/.18));
        pose[8]=alpha();pose[9]=state[13]*6*t*(1-t)/.18;
        return pose;
    }
    public void terminal() { for(int i=0;i<state.length;i+=3){state[i]=state[i+2];state[i+1]=0;} }
    public boolean settled() {
        if(closing)return elapsed>=CLOSE_MILLIS/1000.0;
        for(int i=0;i<state.length;i+=3){
            double tolerance=i/3==4||i/3==5||i/3==7 ? .001 : .35;
            if(Math.abs(state[i]-state[i+2])>=tolerance || Math.abs(state[i+1])>=tolerance*22)return false;
        }
        return true;
    }
}
