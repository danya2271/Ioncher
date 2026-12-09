package dev.ioncher.hook;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.IHomeIconsReady;
import dev.ioncher.bridge.ILauncherAnimation;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Production Shell lease/IPC ordering without real surfaces or injected hooks. */
@RunWith(AndroidJUnit4.class)
public class ShellHomeIconsTest {
    private record Notice(long id, boolean recents, String[] packages, IHomeIconsReady ready) {}
    private static final class Fixture implements AutoCloseable {
        final HandlerThread thread=new HandlerThread("HomeIconsShellTest");
        final Handler handler;
        final LinkedBlockingQueue<Notice> notices=new LinkedBlockingQueue<>();
        final AtomicInteger failures=new AtomicInteger();
        ShellHomeIcons icons;
        Fixture(boolean recents,boolean mask) throws Exception {
            thread.start();handler=new Handler(thread.getLooper());
            var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
            var client=new BridgeClient(context,handler,handler,"icon lease fixture");
            PrivateAccess.field(BridgeClient.class,"launcherUid").setInt(client,Process.myUid());
            var animation=(ILauncherAnimation)Proxy.newProxyInstance(ILauncherAnimation.class.getClassLoader(),
                new Class<?>[]{ILauncherAnimation.class},(proxy,method,args)->{
                    if(method.getName().equals("homeIconState"))notices.add(new Notice((Long)args[0],(Boolean)args[1],(String[])args[2],(IHomeIconsReady)args[3]));
                    return null;
                });
            PrivateAccess.field(BridgeClient.class,"animation").set(client,animation);
            run(()->icons=new ShellHomeIcons(client,42,recents,mask,handler::post,failures::incrementAndGet));
        }
        void run(Work work) throws Exception {
            var done=new CountDownLatch(1);var error=new AtomicReference<Throwable>();
            handler.post(()->{try{work.run();}catch(Throwable e){error.set(e);}finally{done.countDown();}});
            assertTrue(done.await(2,TimeUnit.SECONDS));if(error.get()!=null)throw new AssertionError(error.get());
        }
        Notice next() throws Exception {var notice=notices.poll(2,TimeUnit.SECONDS);assertNotNull("No icon state IPC",notice);return notice;}
        boolean ready() throws Exception {return PrivateAccess.field(ShellHomeIcons.class,"ready").getBoolean(icons);}
        void hide() throws Exception {run(()->icons.hide(new String[]{"test.video"}));}
        @Override public void close() throws Exception {run(()->icons.close());handler.removeCallbacksAndMessages(null);thread.quitSafely();thread.join(1000);}
    }
    private interface Work {void run() throws Exception;}
    @Test public void onlyLatestReadyCanRevealHomeAndClosedLeaseIgnoresLateReplies() throws Exception {
        try(var f=new Fixture(false,true)){
            f.hide();Notice old=f.next();f.hide();Notice next=f.next();
            old.ready.ready(42);f.run(()->assertFalse(f.ready()));
            next.ready.ready(43);f.run(()->assertFalse(f.ready()));
            next.ready.ready(42);f.run(()->assertTrue(f.ready()));
            f.run(()->f.icons.close());Notice release=f.next();
            assertEquals(42,release.id);assertFalse(release.recents);assertEquals(0,release.packages.length);assertNull(release.ready);
            next.ready.ready(42);f.run(()->assertTrue(PrivateAccess.field(ShellHomeIcons.class,"closed").getBoolean(f.icons)));
            assertEquals(0,f.failures.get());
        }
    }
    @Test public void renewalKeepsWindowLeaseAliveWithoutWaitingOnAnotherFrame() throws Exception {
        try(var f=new Fixture(false,true)){
            f.hide();f.next().ready.ready(42);f.run(()->assertTrue(f.ready()));
            f.run(()->((Runnable)PrivateAccess.get(f.icons,"renew")).run());
            Notice renewal=f.next();assertArrayEquals(new String[]{"test.video"},renewal.packages);assertNull(renewal.ready);
            f.run(()->assertTrue(f.ready()));
            f.run(()->f.icons.releaseAfter(null));Thread.sleep(220);
            Notice release=f.next();assertEquals(0,release.packages.length);
        }
    }
    @Test public void handoffKeepsArtworkUntilRevealedHomeFrameAndFinishesExactlyOnce() throws Exception {
        try(var f=new Fixture(false,true)){
            f.hide();Notice hidden=f.next();hidden.ready.ready(42);f.run(()->assertTrue(f.ready()));
            var cleaned=new AtomicInteger();
            f.run(()->f.icons.handoff(cleaned::incrementAndGet));
            Notice revealed=f.next();assertEquals(0,revealed.packages.length);assertNotNull(revealed.ready);
            f.run(()->assertEquals("Artwork removed before revealed HOME frame",0,cleaned.get()));
            revealed.ready.ready(43);f.run(()->assertEquals(0,cleaned.get()));
            revealed.ready.ready(42);revealed.ready.ready(42);
            f.run(()->assertEquals(1,cleaned.get()));
            f.run(()->((Runnable)PrivateAccess.get(f.icons,"handoffTimeout")).run());
            hidden.ready.ready(42);f.run(()->assertEquals("Late callbacks repeated cleanup",1,cleaned.get()));
        }
    }
    @Test public void missingRevealFrameOrCancellationCannotParkHandoffOrCompleteTwice() throws Exception {
        try(var f=new Fixture(true,true)){
            f.hide();f.next().ready.ready(42);f.run(()->{});
            var cleaned=new AtomicInteger();f.run(()->f.icons.handoff(cleaned::incrementAndGet));
            Notice revealed=f.next();
            f.run(()->((Runnable)PrivateAccess.get(f.icons,"handoffTimeout")).run());
            f.run(()->assertEquals(1,cleaned.get()));
            revealed.ready.ready(42);f.run(()->assertEquals(1,cleaned.get()));
        }
        try(var f=new Fixture(true,true)){
            f.hide();f.next();var cleaned=new AtomicInteger();
            f.run(()->f.icons.handoff(cleaned::incrementAndGet));Notice revealed=f.next();
            f.run(()->f.icons.close());f.run(()->assertEquals(1,cleaned.get()));
            revealed.ready.ready(42);f.run(()->assertEquals(1,cleaned.get()));
        }
    }
    @Test public void stoppedHomeDoesNotCancelOpeningButMissingCloseReadinessRecovers() throws Exception {
        try(var opening=new Fixture(false,false);var closing=new Fixture(true,true)){
            opening.hide();closing.hide();opening.next();closing.next();
            Thread.sleep(780);opening.run(()->{});closing.run(()->{});
            assertEquals("OPEN waited on hidden HOME",0,opening.failures.get());
            assertEquals("Missing icon-free frame had no recovery",1,closing.failures.get());
        }
    }
}
