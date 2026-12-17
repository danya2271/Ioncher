package dev.ioncher.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Choreographer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import dev.ioncher.bridge.IFrameCommit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShellWindowMotionTest {
    private static final Rect SOURCE=new Rect(0,0,1080,2400),ICON=new Rect(80,1900,220,2040);
    @Test public void shellClockAppliesWindowWithoutLauncherAndOnlyCommitCompletes() throws Exception {
        HandlerThread thread=new HandlerThread("WindowShellTest");thread.start();Handler handler=new Handler(thread.getLooper());
        var published=new CountDownLatch(1);var ended=new CountDownLatch(1);
        var error=new AtomicReference<Throwable>();var owner=new AtomicReference<ShellWindowMotion>();
        var commit=new AtomicReference<IFrameCommit>();var last=new AtomicReference<RectF>();int[] completions={0},frames={0};
        handler.post(()->{
            try{
                var motion=new ShellWindowMotion(SOURCE,ICON,true,null,new ShellWindowMotion.Output(){
                    @Override public void frame(RectF bounds,float alpha,float depth,float radius,float inset,IFrameCommit ack){
                        assertSame(thread.getLooper(),android.os.Looper.myLooper());frames[0]++;
                        last.set(new RectF(bounds));
                        if(ack!=null){assertEquals(new RectF(SOURCE),bounds);assertEquals(1,alpha,0);assertEquals(1,depth,0);assertEquals(.4f,inset,0);
                            commit.set(ack);published.countDown();}
                    }
                    @Override public void complete(){completions[0]++;ended.countDown();}
                    @Override public void failed(){error.set(new AssertionError("Shell motion failed"));published.countDown();ended.countDown();}
                });
                owner.set(motion);motion.start();long now=System.nanoTime();
                Choreographer.getInstance().removeFrameCallback(motion);
                motion.doFrame(now-1_000_000_000);assertEquals("Old vsync duplicated initial frame",1,frames[0]);
                motion.doFrame(now+80_000_000);assertTrue(last.get().width()>ICON.width());
                motion.doFrame(now+500_000_000);
                assertEquals("Completed before compositor commit",0,completions[0]);
            }catch(Throwable e){error.set(e);published.countDown();ended.countDown();}
        });
        try{
            assertTrue(published.await(2,TimeUnit.SECONDS));if(error.get()!=null)throw new AssertionError(error.get());
            commit.get().committed(1);commit.get().committed(1);assertTrue(ended.await(2,TimeUnit.SECONDS));
            var checked=new CountDownLatch(1);handler.post(()->{assertEquals(1,completions[0]);owner.get().close();checked.countDown();});
            assertTrue(checked.await(2,TimeUnit.SECONDS));
        }finally{handler.post(()->{if(owner.get()!=null)owner.get().close();});thread.quitSafely();thread.join(1000);}
    }
    @Test public void overviewTaskStartsAtTheCardAndWaitsForItsOwnCommit() throws Exception {
        HandlerThread thread=new HandlerThread("OverviewWindowTest");thread.start();Handler handler=new Handler(thread.getLooper());
        var ready=new CountDownLatch(1);var ended=new CountDownLatch(1);var error=new AtomicReference<Throwable>();
        var owner=new AtomicReference<ShellWindowMotion>();var ack=new AtomicReference<IFrameCommit>();
        var last=new AtomicReference<RectF>();var count=new java.util.concurrent.atomic.AtomicInteger();
        Rect card=new Rect(-132,306,562,1539);
        handler.post(()->{
            try {
                var motion=ShellWindowMotion.fromOverview(SOURCE,card,69,dev.ioncher.bridge.AnimationSettings.DEFAULT,
                    new ShellWindowMotion.Output(){
                        @Override public void frame(RectF b,float a,float d,float r,float inset,IFrameCommit commit){
                            last.set(new RectF(b));assertEquals(1,a,0);assertEquals(0,d,0);assertEquals(0,inset,0);
                            if(commit!=null){assertEquals(new RectF(SOURCE),b);assertEquals(0,r,0);ack.set(commit);}
                        }
                        @Override public void complete(){count.incrementAndGet();ended.countDown();}
                        @Override public void failed(){error.set(new AssertionError("Card motion failed"));ready.countDown();}
                    });
                owner.set(motion);motion.start();assertEquals(new RectF(card),last.get());
                long now=System.nanoTime();motion.doFrame(now+100_000_000);assertTrue(last.get().width()>card.width());
                motion.doFrame(now+500_000_000);assertNotNull(ack.get());assertEquals(0,count.get());
            }catch(Throwable e){error.set(e);}finally{ready.countDown();}
        });
        try {
            assertTrue(ready.await(2,TimeUnit.SECONDS));if(error.get()!=null)throw new AssertionError(error.get());
            ack.get().committed(42);ack.get().committed(42);assertTrue(ended.await(2,TimeUnit.SECONDS));
            var checked=new CountDownLatch(1);handler.post(()->{assertEquals(1,count.get());owner.get().close();checked.countDown();});
            assertTrue(checked.await(2,TimeUnit.SECONDS));
        }finally{handler.post(()->{if(owner.get()!=null)owner.get().close();});thread.quitSafely();thread.join(1000);}
    }
    @Test public void retargetUsesCurrentPoseAndCloseCancelsPendingEndpoint() throws Exception {
        HandlerThread thread=new HandlerThread("WindowReverseTest");thread.start();Handler handler=new Handler(thread.getLooper());
        var checked=new CountDownLatch(1);var error=new AtomicReference<Throwable>();
        handler.post(()->{
            ShellWindowMotion motion=null;
            try{
                var last=new AtomicReference<RectF>();int[] completions={0};
                motion=new ShellWindowMotion(SOURCE,ICON,true,null,new ShellWindowMotion.Output(){
                    @Override public void frame(RectF bounds,float a,float d,float r,float inset,IFrameCommit commit){last.set(new RectF(bounds));if(commit!=null)assertEquals(0f,inset,0);}
                    @Override public void complete(){completions[0]++;}
                    @Override public void failed(){fail("Retarget failed");}
                });
                motion.start();motion.doFrame(System.nanoTime()+80_000_000);RectF before=new RectF(last.get());
                motion.retarget(false);
                motion.doFrame(1);assertEquals("Retarget reset visible pose",before,last.get());
                motion.doFrame(System.nanoTime()+350_000_000);assertEquals(new RectF(ICON),last.get());
                motion.close();assertEquals(0,completions[0]);
            }catch(Throwable e){error.set(e);}finally{if(motion!=null)motion.close();checked.countDown();}
        });
        try{assertTrue(checked.await(2,TimeUnit.SECONDS));if(error.get()!=null)throw new AssertionError(error.get());}
        finally{thread.quitSafely();thread.join(1000);}
    }
}
