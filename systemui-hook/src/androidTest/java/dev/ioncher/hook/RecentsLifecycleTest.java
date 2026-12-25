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
        int starts;
        static IBinder asRunner(IBinder binder) { return binder; }
        static void sourceInfo(int type, long time) {}
        public IBinder start(android.app.PendingIntent home, android.content.Intent intent,
                             android.os.Bundle options, Object app, Object runner) {
            assertNotNull(home); assertNotNull(options); assertNotNull(runner);
            starts++;
            return null;
        }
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
        boolean finishedHome, userLeave;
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
                    finishedHome = (Boolean) args[0]; userLeave = (Boolean) args[1];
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
        void readyToStart() throws Exception {
            Method start = PendingHandler.class.getDeclaredMethod("start", android.app.PendingIntent.class,
                android.content.Intent.class, android.os.Bundle.class, Object.class, Object.class);
            start.setAccessible(true);
            set(access, "start", start);
            // The test APK cannot resolve SystemUI's hidden options/Stub methods.
            // Only verify scheduling and start, not framework option serialization.
            Method asRunner = PendingHandler.class.getDeclaredMethod("asRunner", IBinder.class);
            Method sourceInfo = PendingHandler.class.getDeclaredMethod("sourceInfo", int.class, long.class);
            asRunner.setAccessible(true); sourceInfo.setAccessible(true);
            set(access, "asInterface", asRunner);
            set(access, "transientLaunch", android.app.ActivityOptions.class.getMethod("getLaunchBounds"));
            set(access, "sourceInfo", sourceInfo);
        }
        void attachController() throws Exception {
            set(session,"controller",controller);
            set(session,"finish",Class.forName("android.view.IRecentsAnimationController")
                .getMethod("finish",boolean.class,boolean.class));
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
            set(fixture.session, "originTask", 73);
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
    @Test public void freshDownOnlyReleasesTheMatchingAbandonedProviderDrag() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            f.attachController();
            var owner = new android.os.Binder();
            set(f.session, "lifetime", owner);
            set(f.session, "gestureDownAt", 900L);
            f.interactive.abandonProviderDrag(41, 0, 900, owner);
            f.interactive.abandonProviderDrag(42, 0, 899, owner);
            f.interactive.abandonProviderDrag(42, 0, 900, new android.os.Binder());
            set(f.session, "destination", dev.ioncher.bridge.Protocol.GESTURE_HOME);
            f.interactive.abandonProviderDrag(42, 0, 900, owner);
            f.drain();
            assertEquals(0, f.finishes);
            set(f.session, "destination", dev.ioncher.bridge.Protocol.GESTURE_DRAG);
            f.interactive.abandonProviderDrag(42, 0, 900, owner);
            f.interactive.abandonProviderDrag(42, 0, 900, owner);
            f.drain();
            assertEquals(1, f.finishes);
            assertFalse(f.finishedHome);
            assertEquals("input-replaced", get(f.session, "endReason"));
        });
        main(() -> assertNull(get(fixture[0].interactive, "active")));
    }
    @Test public void shellStartsDuringDragBeforePipEligibilityIsKnown() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture(); f.readyToStart();
            call(f.session,"start",new Class<?>[0]);
            assertFalse("Shell startup was deferred until release", f.queue.isEmpty());
            f.drain();
            assertEquals(1,((PendingHandler)f.access.handler).starts);
            assertEquals(dev.ioncher.bridge.Protocol.GESTURE_DRAG,get(f.session,"destination"));
            assertFalse(((java.util.concurrent.atomic.AtomicBoolean)get(f.session,"done")).get());
            f.requestFinish(); f.drain();
            // start() captured this looper as Shell. Never cancel inside its current dispatch.
            assertEquals(0, f.pending.cancels);
            assertSame(f.session, get(f.interactive, "active"));
        });
        main(() -> {
            Fixture f = fixture[0];
            f.drain();
            assertEquals(1, f.pending.cancels);
            assertEquals(0, f.finishes);
        });
        main(() -> assertNull(get(fixture[0].interactive, "active")));
    }
    @Test public void autoPipHomeFinishesTheOwnedControllerWithUserLeaveExactlyOnce() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture(); set(f.session,"autoPipOnHome",true); f.attachController();
            set(f.session,"published",true);
            set(f.session,"destination",dev.ioncher.bridge.Protocol.GESTURE_HOME);
            call(f.session,"drainInput",new Class<?>[0]);
            call(f.session,"drainInput",new Class<?>[0]);
            f.drain();
            assertEquals(1,f.finishes); assertEquals(0,f.pending.cancels);
            assertTrue(f.finishedHome); assertTrue(f.userLeave);
            assertEquals("platform-pip-home",get(f.session,"endReason"));
            assertEquals(List.of("finish","shell-cleanup"),f.events);
        });
        main(() -> assertNull(get(fixture[0].interactive,"active")));
    }
    @Test public void earlyPipHomeWaitsForControllerAndWatchdogStillRecoversPendingRunner() {
        Fixture[] fixture = new Fixture[1];
        main(() -> {
            Fixture f = fixture[0] = new Fixture();
            set(f.session,"destination",dev.ioncher.bridge.Protocol.GESTURE_HOME);
            call(f.session,"drainInput",new Class<?>[0]);
            assertTrue(f.queue.isEmpty());
            assertFalse(((java.util.concurrent.atomic.AtomicBoolean)get(f.session,"done")).get());
            assertSame(f.session,get(f.interactive,"active"));
            ((Runnable)get(f.session,"timeout")).run(); f.drain();
            assertEquals(1,f.pending.cancels); assertEquals(0,f.finishes);
            assertEquals("watchdog",get(f.session,"endReason"));
        });
        main(() -> assertNull(get(fixture[0].interactive,"active")));
    }
    @Test public void autoPipOverviewFinishesWithoutUserLeaveAndCancelReturnsToApp() {
        main(() -> {
            for (boolean overview : new boolean[]{false,true}) {
                Fixture f = new Fixture(); f.attachController();
                set(f.session,"autoPipOnHome",true);
                set(f.session,"browsing",overview);
                call(f.session,"finish",new Class<?>[]{boolean.class},overview); f.drain();
                assertEquals(1,f.finishes); assertEquals(overview,f.finishedHome);
                assertFalse("PiP was requested without a HOME release",f.userLeave);
            }
        });
    }
    @Test public void shellCancelSuppressesQueuedPipHomeCompletion() {
        main(() -> {
            Fixture f = new Fixture(); set(f.session,"autoPipOnHome",true); f.attachController();
            set(f.session,"published",true);
            set(f.session,"destination",dev.ioncher.bridge.Protocol.GESTURE_HOME);
            call(f.session,"drainInput",new Class<?>[0]); f.shellCancel(); f.drain();
            assertEquals(0,f.finishes); assertEquals(0,f.pending.cancels);
        });
    }
    @Test public void nonAutoPipDoesNotSkipSettlementAndHomeStillSendsUserLeave() {
        Fixture[] fixture=new Fixture[1];
        main(() -> {
            Fixture f=fixture[0]=new Fixture(); f.attachController();
            set(f.session,"published",true);
            set(f.session,"destination",dev.ioncher.bridge.Protocol.GESTURE_HOME);
            call(f.session,"drainInput",new Class<?>[0]);
            assertFalse(((java.util.concurrent.atomic.AtomicBoolean)get(f.session,"done")).get());
            assertEquals("pending",get(f.session,"endReason"));
            call(f.session,"finish",new Class<?>[]{boolean.class},true); f.drain();
            assertEquals(1,f.finishes); assertTrue(f.finishedHome); assertTrue(f.userLeave);
        });
        main(() -> assertNull(get(fixture[0].interactive,"active")));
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
