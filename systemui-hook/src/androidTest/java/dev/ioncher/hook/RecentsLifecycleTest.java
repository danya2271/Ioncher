package dev.ioncher.hook;

import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise the real session code with a FIFO Shell executor and capability-free controller. */
@RunWith(AndroidJUnit4.class)
public class RecentsLifecycleTest {
    static final class PendingController {
        private final PendingRecentsCancelTest.Runner mListener;
        int cancels;
        PendingController(IBinder binder) { mListener = () -> binder; }
        private void cancel(boolean home, boolean screenshots, String reason) {
            assertFalse(home);
            assertFalse(screenshots);
            cancels++;
        }
    }
    static final class PendingHandler {
        private final ArrayList<PendingController> mControllers = new ArrayList<>();
    }
    static final class Fixture {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final List<String> events = new ArrayList<>();
        final RecentsAccess access = new RecentsAccess();
        final InteractiveRecents interactive;
        final BridgeClient client;
        final Object session, controller, runner;
        final PendingController pending;
        int finishes, afters;
        boolean throwFinish;
        Fixture() throws Exception {
            var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            var main = new Handler(Looper.getMainLooper());
            client = new BridgeClient(context, main, main, "lifecycle test, no connected client");
            interactive = new InteractiveRecents(context, main, client, access);
            access.executor = queue::addLast;
            Class<?> sessionType = Class.forName(InteractiveRecents.class.getName() + "$Session");
            Constructor<?> constructor = sessionType.getDeclaredConstructor(InteractiveRecents.class, long.class);
            constructor.setAccessible(true);
            session = constructor.newInstance(interactive, 42L);
            set(interactive, "active", session);
            runner = call(session, "prepareRunner", new Class<?>[0]);
            pending = new PendingController((IBinder) get(session, "runner"));
            var handler = new PendingHandler();
            handler.mControllers.add(pending);
            access.handler = handler;
            set(access, "pendingCancel", new PendingRecentsCancel(PendingHandler.class,
                PendingController.class, PendingRecentsCancelTest.Runner.class));
            Class<?> type = Class.forName("android.view.IRecentsAnimationController");
            controller = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
                if (method.getName().equals("finish")) {
                    finishes++;
                    if (throwFinish) throw new IllegalStateException("Test controller failure");
                    events.add("finish");
                    queue.addLast(() -> {
                        try { assertSame("Admission released before Shell cleanup", session, get(interactive, "active")); }
                        catch (Exception error) { throw new AssertionError(error); }
                        events.add("shell-cleanup");
                    });
                }
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return null;
            });
        }
        void requestFinish() throws Exception {
            call(session, "finish", new Class<?>[]{boolean.class, Runnable.class}, false, (Runnable) () -> afters++);
        }
        void lateStart() throws Exception {
            // done=true skips target extraction: no real surfaces are supplied.
            call(session, "started", new Class<?>[]{Object.class, Object[].class, Object[].class},
                controller, null, null);
        }
        void shellCancel() throws Exception {
            Field cancelled = session.getClass().getDeclaredField("shellCancelled");
            cancelled.setAccessible(true);
            ((java.util.concurrent.atomic.AtomicBoolean) cancelled.get(session)).set(true);
            call(session, "cancelled", new Class<?>[0]);
        }
        void drain() {
            while (!queue.isEmpty()) queue.removeFirst().run();
        }
    }
    interface Checked { void run() throws Exception; }
    private static void main(Checked action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try { action.run(); } catch (Exception error) { throw new AssertionError(error); }
        });
    }
    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
    private static Object call(Object owner, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = owner.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(owner, args);
    }
    @Test public void parallelGestureMayYieldOnlyToItsOwnPendingShellTransition() {
        main(() -> {
            var fixture = new Fixture();
            var token = new android.os.Binder();
            set(fixture.session, "parallelToken", token);
            set(fixture.session, "platformOrigin", 73);
            assertNull(fixture.interactive.pendingGesture(null));
            assertNull(fixture.interactive.pendingGesture(new android.os.Binder()));
            var request = fixture.interactive.pendingGesture(token);
            assertNotNull(request);
            assertEquals(73, request.taskId());
            assertTrue(request.install().test(new GestureHandoff()));
            fixture.requestFinish();
            assertNull(fixture.interactive.pendingGesture(token));
            assertFalse(request.install().test(new GestureHandoff()));
            fixture.drain();
        });
    }
    @Test public void lateStartBeforeFinishQueueDoesNotStealCompletion() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.requestFinish();
            f.lateStart();
            assertEquals(0, f.finishes);
            f.drain();
            assertEquals(1, f.finishes);
            assertEquals(0, f.pending.cancels);
            assertEquals(List.of("finish", "shell-cleanup"), f.events);
            assertSame(f.session, get(f.interactive, "active"));
        });
        main(() -> {
            Fixture f = fixture[0];
            assertNull(get(f.interactive, "active"));
            assertEquals(1, f.afters);
            f.requestFinish();
            f.drain();
            assertEquals(1, f.finishes);
            assertEquals(1, f.afters);
        });
    }
    @Test public void pendingCancelThenLateStartNeverCallsControllerFinish() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.requestFinish();
            f.queue.removeFirst().run();
            assertEquals(1, f.pending.cancels);
            assertSame(f.session, get(f.interactive, "active"));
            f.lateStart();
            f.drain();
            assertEquals(0, f.finishes);
        });
        main(() -> assertNull(get(fixture[0].interactive, "active")));
    }
    @Test public void platformPipGestureCompletesWithoutTouchingAnyShellController() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            set(f.session,"platformGesture",true);
            f.requestFinish();f.requestFinish();
            assertTrue("Platform HOME queued a Shell operation",f.queue.isEmpty());
            assertEquals(0,f.finishes);assertEquals(0,f.pending.cancels);
        });
        main(() -> {
            Fixture f=fixture[0];
            assertNull(get(f.interactive,"active"));
            assertEquals(1,f.afters);assertEquals(0,f.finishes);assertEquals(0,f.pending.cancels);
        });
    }
    @Test public void manifestOnlyPipDoesNotBypassTheLiveProviderHomePath() {
        Fixture[] fixture=new Fixture[1];
        main(() -> {
            Fixture f=fixture[0]=new Fixture();
            call(f.session,"configureGesture",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},
                ForegroundTasksTest.pipTask(false,false));
            assertEquals(false,get(f.session,"platformGesture"));
            assertEquals(false,get(f.session,"pipTask"));
            set(f.session,"destination",dev.ioncher.bridge.Protocol.GESTURE_HOME);
            call(f.session,"drainInput",new Class<?>[0]);
            assertFalse(((java.util.concurrent.atomic.AtomicBoolean)get(f.session,"done")).get());
            assertEquals("pending",get(f.session,"endReason"));
            f.requestFinish();f.lateStart();f.drain();
            assertEquals(1,f.finishes);
        });
        main(() -> assertNull(get(fixture[0].interactive,"active")));
    }
    @Test public void configuredPipUsesCapabilityFreeProviderRecovery() {
        Fixture[] fixture=new Fixture[1];
        main(() -> {
            Fixture f=fixture[0]=new Fixture();
            call(f.session,"configureGesture",new Class<?>[]{android.app.ActivityManager.RunningTaskInfo.class},
                ForegroundTasksTest.pipTask(true,true));
            assertEquals(true,get(f.session,"platformGesture"));
            assertEquals(true,get(f.session,"pipTask"));
            f.requestFinish();
            assertTrue(f.queue.isEmpty());
        });
        main(() -> {
            Fixture f=fixture[0];
            assertNull(get(f.interactive,"active"));
            assertEquals(0,f.finishes);assertEquals(0,f.pending.cancels);
        });
    }
    @Test public void shellCancelBeforeQueuedFinishSuppressesFinishAndTaskLaunch() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.requestFinish();
            f.lateStart();
            f.shellCancel();
            f.drain();
            assertEquals(0, f.finishes);
            assertEquals(0, f.pending.cancels);
        });
        main(() -> {
            assertNull(get(fixture[0].interactive, "active"));
            assertEquals(0, fixture[0].afters);
        });
    }
    @Test public void homeEndpointRetainsControllerUntilRevealedIconFrameAndIgnoresDuplicateAck() throws Exception {
        Fixture[] fixture = new Fixture[1];
        var reveal = new java.util.concurrent.atomic.AtomicReference<dev.ioncher.bridge.IHomeIconsReady>();
        var requested = new java.util.concurrent.CountDownLatch(1);
        main(() -> {
            Fixture f=fixture[0]=new Fixture();
            set(f.session,"controller",f.controller);
            set(f.session,"finish",Class.forName("android.view.IRecentsAnimationController")
                .getMethod("finish",boolean.class,boolean.class));
            set(f.client,"launcherUid",android.os.Process.myUid());
            var animation=(dev.ioncher.bridge.ILauncherAnimation)Proxy.newProxyInstance(
                dev.ioncher.bridge.ILauncherAnimation.class.getClassLoader(),
                new Class<?>[]{dev.ioncher.bridge.ILauncherAnimation.class},(proxy,method,args)->{
                    if(method.getName().equals("homeIconState") && ((String[])args[2]).length==0 && args[3]!=null){
                        reveal.set((dev.ioncher.bridge.IHomeIconsReady)args[3]);requested.countDown();
                    }
                    return null;
                });
            set(f.client,"animation",animation);
            set(f.session,"homeIcons",new ShellHomeIcons(f.client,42,true,true,f.queue::addLast,()->fail("Unexpected hide timeout")));
            set(f.session,"homeIconEndpoint",true);
            call(f.session,"finish",new Class<?>[]{boolean.class,Runnable.class},true,(Runnable)()->f.afters++);
            f.drain();
            assertEquals("Controller finished while HOME still lacked its icon",0,f.finishes);
            assertSame(f.session,get(f.interactive,"active"));
        });
        assertTrue(requested.await(1,java.util.concurrent.TimeUnit.SECONDS));
        reveal.get().ready(42);reveal.get().ready(42);
        main(()->{fixture[0].drain();assertEquals(1,fixture[0].finishes);});
        main(()->{
            Fixture f=fixture[0];assertNull(get(f.interactive,"active"));
            assertEquals(1,f.afters);assertEquals(List.of("finish","shell-cleanup"),f.events);
        });
    }
    @Test public void finishFailureRetainsAdmissionAndDisablesFurtherRecovery() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.throwFinish = true;
            f.requestFinish();
            f.lateStart();
            f.drain();
            assertEquals(1, f.finishes);
            assertEquals(0, f.afters);
            assertSame(f.session, get(f.interactive, "active"));
            assertEquals(true, get(f.access, "recoveryFailed"));
            f.shellCancel();
            f.drain();
        });
        main(() -> {
            Fixture f = fixture[0];
            assertNull("Shell cancellation must release failed session", get(f.interactive, "active"));
            assertEquals(true, get(f.access, "recoveryFailed"));
            assertEquals(0, f.afters);
            f.shellCancel();
            f.drain();
            assertEquals(1, f.finishes);
        });
    }
    @Test public void providerDrainAcknowledgesOnlyAfterShellCleanupAndAdmissionRelease() {
        Fixture[] fixture = new Fixture[1];
        int[] drained = {0};
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.requestFinish();
            f.lateStart();
            f.interactive.stopAndDrain(() -> drained[0]++);
            assertEquals(0, drained[0]);
        });
        main(() -> {
            Fixture f = fixture[0];
            assertEquals(0, drained[0]);
            assertSame(f.session, get(f.interactive, "active"));
            f.drain();
            assertEquals(0, drained[0]);
        });
        main(() -> assertNull(get(fixture[0].interactive, "active")));
        main(() -> {
            assertEquals(1, drained[0]);
            assertEquals(List.of("finish", "shell-cleanup"), fixture[0].events);
        });
    }
    @Test public void newHomeLaunchWaitsForShellCleanupAndReleasesAdmission() throws Exception {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            fixture[0] = new Fixture();
            set(fixture[0].session, "controller", fixture[0].controller);
            set(fixture[0].session, "finish", Class.forName("android.view.IRecentsAnimationController")
                .getMethod("finish", boolean.class, boolean.class));
        });
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var result = worker.submit(() -> fixture[0].interactive.finishForLaunch());
            // Main posts the finish; a following main barrier sees the queued Shell operation.
            long deadline = android.os.SystemClock.uptimeMillis() + 1000;
            while (fixture[0].queue.isEmpty() && android.os.SystemClock.uptimeMillis() < deadline) {
                main(() -> {});
                Thread.yield();
            }
            main(() -> {
                assertFalse(fixture[0].queue.isEmpty());
                assertSame(fixture[0].session, get(fixture[0].interactive, "active"));
                fixture[0].drain();
            });
            assertTrue("Launch admission failed to observe Shell completion", result.get(1,
                java.util.concurrent.TimeUnit.SECONDS));
            main(() -> {
                assertNull(get(fixture[0].interactive, "active"));
                assertEquals(1, fixture[0].finishes);
                assertEquals(List.of("finish", "shell-cleanup"), fixture[0].events);
            });
        } finally { worker.shutdownNow(); }
    }
}
