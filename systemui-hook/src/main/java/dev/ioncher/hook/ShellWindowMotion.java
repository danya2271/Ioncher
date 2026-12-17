package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.BackdropMotion;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.WindowTrajectory;
import java.util.concurrent.atomic.AtomicBoolean;

/** One Shell vsync -> native trajectory -> one compositor transaction, with commit recovery. */
final class ShellWindowMotion implements Choreographer.FrameCallback {
    interface Output {
        void frame(RectF bounds,float alpha,float depth,float radius,float wallpaperInset,IFrameCommit committed);
        void complete();
        void failed();
    }
    private final Output output;
    private final AnimationSettings settings;
    private final float[] source,icon;
    private final Choreographer clock=Choreographer.getInstance();
    private final Handler owner=new Handler(Looper.myLooper());
    private final RectF bounds=new RectF();
    private WindowTrajectory state;
    private long lastTime;
    private int generation;
    private boolean closed,endpoint,completed;
    private final Runnable fallback;
    ShellWindowMotion(Rect source,Rect icon,boolean opening,double[] snapshot,Output output) {
        this(source, icon, opening, snapshot, opening ? 0f : BackdropMotion.CLOSE_INSET, 0f, false, AnimationSettings.DEFAULT, output);
    }
    ShellWindowMotion(Rect source,Rect icon,boolean opening,double[] snapshot,float wallpaperInset,float wallpaperVelocity,
                      boolean continuing, AnimationSettings settings, Output output) {
        this(source, icon, settings, output, new WindowTrajectory(rect(source), rect(icon), opening, snapshot,
            wallpaperInset, wallpaperVelocity, continuing, settings));
    }
    private ShellWindowMotion(Rect source, Rect icon, AnimationSettings settings, Output output, WindowTrajectory state) {
        this.source=rect(source);this.icon=rect(icon);this.output=output;this.settings=settings;this.state=state;
        fallback=()->{if(!closed && endpoint)complete();};
    }
    static ShellWindowMotion fromOverview(Rect source, Rect card, float radius, AnimationSettings settings, Output output) {
        return new ShellWindowMotion(source, card, settings, output,
            WindowTrajectory.fromOverview(rect(source), rect(card), radius, settings));
    }
    private static float[] rect(Rect r){return new float[]{r.left,r.top,r.right,r.bottom};}
    void start(){lastTime=System.nanoTime();publish(false);if(!closed)clock.postFrameCallback(this);}
    void retarget(boolean opening){
        if(closed)return;
        generation++;endpoint=false;owner.removeCallbacks(fallback);
        state=new WindowTrajectory(source,icon,opening,state.snapshot(),state.wallpaperInset(),state.wallpaperVelocity(),true,settings);lastTime=System.nanoTime();
        clock.removeFrameCallback(this);clock.postFrameCallback(this);
    }
    @Override public void doFrame(long nanos){
        if(closed || endpoint)return;
        if(nanos<=lastTime){clock.postFrameCallback(this);return;}
        try {
            long next=Math.max(lastTime,nanos);
            state.step((next-lastTime)/1e9);lastTime=next;
            boolean terminal=state.settled();
            publish(terminal);
            if(!closed && !endpoint)clock.postFrameCallback(this);
        }catch(RuntimeException error){close();output.failed();}
    }
    private void publish(boolean terminal){
        bounds.set((float)state.value(0),(float)state.value(1),(float)state.value(2),(float)state.value(3));
        IFrameCommit commit=null;
        if(terminal){
            endpoint=true;int token=generation;var acknowledged=new AtomicBoolean();
            owner.postDelayed(fallback,160);
            commit=new IFrameCommit.Stub(){
                @Override public void committed(long id){owner.post(()->{
                    if(!closed && token==generation && acknowledged.compareAndSet(false,true)){
                        owner.removeCallbacks(fallback);complete();
                    }
                });}
            };
        }
        output.frame(bounds,state.alpha(),state.depth(),state.radius(),state.wallpaperInset(),commit);
    }
    double[] snapshot() { return state.snapshot(); }
    float wallpaperVelocity() { return state.wallpaperVelocity(); }
    private void complete(){if(!completed){completed=true;output.complete();}}
    void close(){closed=true;generation++;clock.removeFrameCallback(this);owner.removeCallbacks(fallback);}
}
