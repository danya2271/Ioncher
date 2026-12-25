package dev.ioncher.hook;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RecentsDispatchTest {
    // Set the exact captured executor/Looper pair; never use a real Shell transition.
    private static void capture(RecentsAccess access, Executor executor, Looper looper) throws Exception {
        Class<?> type=Class.forName("dev.ioncher.hook.RecentsAccess$ShellThread");
        var constructor=type.getDeclaredConstructor(Executor.class,Looper.class); constructor.setAccessible(true);
        var field=RecentsAccess.class.getDeclaredField("shellThread"); field.setAccessible(true);
        field.set(access,constructor.newInstance(executor,looper));
    }
    @Test public void sameLooperIsInlineOnlyForTheProvenCapturedExecutor() throws Exception {
        HandlerThread thread=new HandlerThread("ShellDispatchTest"); thread.start();
        var done=new CountDownLatch(1); var failure=new AtomicReference<Throwable>();
        new Handler(thread.getLooper()).post(() -> {
            try {
                var access=new RecentsAccess(); var queue=new ArrayDeque<Runnable>();
                Executor shell=queue::addLast; access.executor=shell;
                var calls=new AtomicInteger();
                access.execute(calls::incrementAndGet);
                assertEquals("Unproven Looper ran inline",0,calls.get());
                queue.removeFirst().run(); assertEquals(1,calls.get());
                capture(access,shell,thread.getLooper()); access.execute(calls::incrementAndGet);
                assertEquals(2,calls.get()); assertTrue(queue.isEmpty());
                var error=new IllegalStateException("Callback failure");
                assertSame(error,assertThrows(IllegalStateException.class,()->access.execute(()->{calls.incrementAndGet();throw error;})));
                assertEquals("Callback retried after failure",3,calls.get()); assertTrue(queue.isEmpty());
                Executor replacement=queue::addLast; access.executor=replacement;
                access.execute(calls::incrementAndGet); assertEquals(3,calls.get());
                queue.removeFirst().run(); assertEquals(4,calls.get());
                capture(access,replacement,null); access.execute(calls::incrementAndGet);
                assertEquals("Missing Looper ran inline",4,calls.get()); queue.removeFirst().run();
                assertEquals(5,calls.get());
            } catch(Throwable error) { failure.set(error); } finally { done.countDown(); }
        });
        try { assertTrue(done.await(2,TimeUnit.SECONDS)); if(failure.get()!=null) throw new AssertionError(failure.get()); }
        finally { thread.quitSafely(); thread.join(1000); }
    }
    @Test public void finishCannotReenterShellBeforeTheIncomingMergeIsRecorded() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var shell = new Handler(Looper.getMainLooper());
        var access = new RecentsAccess();
        access.executor = action -> {
            if (Looper.myLooper() == shell.getLooper()) action.run();
            else if (!shell.post(action)) throw new IllegalStateException("Test looper stopped");
        };
        capture(access, access.executor, shell.getLooper());
        var order = new java.util.ArrayList<String>();
        instrumentation.runOnMainSync(() -> {
            // Same-process onTasksAppeared arrives before onMerged records the incoming transition.
            access.execute(() -> access.enqueueFinish(() -> order.add("finish")));
            order.add("merged");
            assertEquals(java.util.List.of("merged"), order);
        });
        instrumentation.runOnMainSync(() -> assertEquals(java.util.List.of("merged", "finish"), order));
    }
    @Test public void foreignCallerRemainsOnTheCapturedShellQueue() throws Exception {
        HandlerThread thread=new HandlerThread("ShellForeignDispatchTest"); thread.start();
        try {
            var access=new RecentsAccess(); var queue=new ArrayDeque<Runnable>(); Executor shell=queue::addLast;
            access.executor=shell; capture(access,shell,thread.getLooper());
            assertNotSame(thread.getLooper(),Looper.myLooper());
            var calls=new AtomicInteger(); access.execute(calls::incrementAndGet);
            assertEquals(0,calls.get()); assertEquals(1,queue.size()); queue.removeFirst().run(); assertEquals(1,calls.get());
        } finally { thread.quitSafely(); thread.join(1000); }
    }
}
