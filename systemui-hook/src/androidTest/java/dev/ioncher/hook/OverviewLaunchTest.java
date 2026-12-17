package dev.ioncher.hook;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OverviewLaunchTest {
    static Object call(Object owner,String name,Class<?>[] args,Object...values)throws Exception {
        Method m=owner.getClass().getDeclaredMethod(name,args);m.setAccessible(true);return m.invoke(owner,values);
    }
    static void set(Object owner,String name,Object value)throws Exception {
        Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);f.set(owner,value);
    }
    static Object get(Object owner,String name)throws Exception {
        Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    interface Checked { void run() throws Exception; }
    static void main(Checked action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            try {action.run();}catch(Exception e){throw new AssertionError(e);}
        });
    }
    private HomeTransitionController controller() {
        var ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();var main=new Handler(Looper.getMainLooper());
        return new HomeTransitionController(ctx,main,new BridgeClient(ctx,main,main,"overview ticket fixture"));
    }
    private Object ticket(HomeTransitionController owner,Runnable done) throws Exception {
        Class<?> type=Class.forName(HomeTransitionController.class.getName()+"$OverviewLaunch");
        Constructor<?> c=type.getDeclaredConstructor(HomeTransitionController.class,int.class,int.class,String.class,
            Rect.class,float.class,Runnable.class);c.setAccessible(true);
        Object ticket=c.newInstance(owner,42,0,"not.installed.pip",new Rect(-132,306,562,1539),69f,done);
        set(owner,"overviewLaunch",ticket);return ticket;
    }
    @Test public void onlyTheExpectedTaskAndUserMatchAndAdmissionConsumesTheTicketOnce() {
        var finished=new AtomicInteger();Object[] request=new Object[1];
        main(()->{
            var owner=controller();Object t=request[0]=ticket(owner,finished::incrementAndGet);
            var task=ForegroundTasksTest.pipTask(true,true);task.taskId=42;
            assertEquals(true,call(t,"matches",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},task));
            task.taskId=43;assertEquals(false,call(t,"matches",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},task));
            task.taskId=42;task.userId=10;
            assertEquals(false,call(t,"matches",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},task));
            task.userId=0;task.baseActivity=new android.content.ComponentName("wrong.app","wrong.app.Main");
            assertEquals(false,call(t,"matches",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},task));
            assertEquals(true,call(t,"claim",new Class<?>[0]));assertNull(get(owner,"overviewLaunch"));
            assertEquals(false,call(t,"claim",new Class<?>[0]));assertEquals(0,finished.get());
            call(t,"finish",new Class<?>[0]);call(t,"finish",new Class<?>[0]);
        });
        main(()->assertEquals(1,finished.get()));
    }
    @Test public void overviewReleaseWaitsForFinalTransactionWithBoundedRecovery() throws Exception {
        var owner = controller();
        for (boolean apply : new boolean[]{true, false}) {
            var calls = new AtomicInteger();
            var finished = new java.util.concurrent.CountDownLatch(1);
            try (var tx = new android.view.SurfaceControl.Transaction()) {
                main(() -> {
                    var request = ticket(owner, () -> { calls.incrementAndGet(); finished.countDown(); });
                    assertEquals(true, call(request,"claim",new Class<?>[0]));
                    assertEquals(true, call(request,"finishAfterCommit",
                        new Class<?>[]{android.view.SurfaceControl.Transaction.class, java.util.concurrent.Executor.class},
                        tx, (java.util.concurrent.Executor) Runnable::run));
                    assertEquals(0,calls.get());
                    if (apply) tx.apply();
                });
                assertTrue(finished.await(2,java.util.concurrent.TimeUnit.SECONDS));
                if (!apply) tx.apply(); // Late callback after the fallback must be harmless.
                SystemClock.sleep(200);
                assertEquals(1,calls.get());
            }
        }
    }
    @Test public void staleCancellationCannotRemoveTheNextSessionsRequestAndExpiredTicketsCannotClaim() {
        var first=new AtomicInteger();var second=new AtomicInteger();
        main(()->{
            var owner=controller();Runnable old=first::incrementAndGet;Object a=ticket(owner,old);
            call(a,"finish",new Class<?>[0]);Runnable current=second::incrementAndGet;Object b=ticket(owner,current);
            owner.cancelOverview(old);assertSame(b,get(owner,"overviewLaunch"));
            set(b,"expires",SystemClock.uptimeMillis()-1);
            assertEquals(false,call(b,"claim",new Class<?>[0]));
            owner.cancelOverview(current);owner.cancelOverview(current);assertNull(get(owner,"overviewLaunch"));
        });
        main(()->{assertEquals(1,first.get());assertEquals(1,second.get());});
    }
}
