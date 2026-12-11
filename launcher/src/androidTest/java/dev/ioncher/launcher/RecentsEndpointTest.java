package dev.ioncher.launcher;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcel;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.launcher.motion.RecentsAnimation;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RecentsEndpointTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);

    private static SurfaceControl copySurface(SurfaceView view) {
        Parcel parcel = Parcel.obtain();
        try {
            view.getSurfaceControl().writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return SurfaceControl.CREATOR.createFromParcel(parcel);
        } finally { parcel.recycle(); }
    }

    @Test public void midLaunchHomeStartsAtInheritedPoseAndReachesIconBeforeFinishing() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<RecentsAnimation>();
        var inherited = new CountDownLatch(1);
        var layoutRefreshed = new CountDownLatch(1);
        var geometryChanged = new AtomicReference<kotlin.jvm.functions.Function0<kotlin.Unit>>();
        var endpoint = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        Rect source = new Rect(0, 0, 1080, 1920), icon = new Rect(780, 1580, 940, 1740);
        RectF pose = new RectF(250, 400, 830, 1430);
        var host = new RecentsAnimation.Host() {
            @Override public void show(List<Bundle> tasks,
                    kotlin.jvm.functions.Function1<? super Integer, kotlin.Unit> choose,
                    kotlin.jvm.functions.Function0<kotlin.Unit> home) {}
            @Override public Rect cardBounds(int id) { return new Rect(130, 280, 950, 1680); }
            @Override public void progress(float value) {}
            @Override public void hide() {}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback) {
                geometryChanged.set(callback);
            }
            @Override public void input(MotionEvent event) {}
            @Override public void returningHome() {}
        };
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity()); surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            RecentsAnimation.Companion.setHost(host);
            var motion = new RecentsAnimation(() -> kotlin.Unit.INSTANCE); animator.set(motion);
            Bundle task = new Bundle();
            task.putInt("taskId", 42); task.putString("package", "test.app");
            task.putParcelable("leash", copySurface(surface.get()));
            task.putParcelable("bounds", source); task.putParcelable("icon", icon);
            task.putDoubleArray("motion", new double[]{250, -200, 400, -300, 830, 200, 1430, 300,
                1, 0, .53, .4, 24, -10});
            motion.start(97, new Bundle[]{task}, new IRecentsSession.Stub() {
                    @Override public void overviewSettled(long id) {}
                @Override public void frame(long id, int[] ids, RectF[] bounds, float[] alpha,
                        float[] radius, float depth, int destination, float overviewTravel, float overviewBlend, IFrameCommit committed) {
                    try {
                        if (inherited.getCount() != 0) {
                            assertEquals("Gesture jumped to fullscreen", pose, bounds[0]);
                            assertEquals(1f, alpha[0], 0); assertEquals(.53f, depth, .00001f);
                            assertEquals(24f, radius[0], 0); inherited.countDown();
                            new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                                geometryChanged.get().invoke());
                        } else if (layoutRefreshed.getCount() != 0) {
                            assertEquals("Layout refresh confused depth with finger travel", pose, bounds[0]);
                            assertEquals(.53f, depth, .00001f);
                            layoutRefreshed.countDown();
                            motion.progress(id, 0, Protocol.GESTURE_HOME, 0, 0);
                        }
                        if (committed != null) {
                            assertEquals(new RectF(icon), bounds[0]);
                            assertEquals(0f, alpha[0], 0); assertEquals(0f, depth, 0);
                            endpoint.countDown(); committed.committed(id);
                        }
                    } catch (Throwable error) { failure.set(error); inherited.countDown(); endpoint.countDown(); }
                }
                @Override public void finish(long id, boolean home) {
                    if (!home || endpoint.getCount() != 0)
                        failure.set(new AssertionError("Transition finished before reaching HOME icon"));
                    finished.countDown();
                }
                @Override public void launchTask(long id, int taskId) { failure.set(new AssertionError("Unexpected launch")); }
            });
            assertTrue(inherited.await(2, TimeUnit.SECONDS));
            assertTrue(layoutRefreshed.await(2, TimeUnit.SECONDS));
            assertTrue(endpoint.await(2, TimeUnit.SECONDS));
            assertTrue(finished.await(1, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError(failure.get());
            motion.ended(97);
        } finally {
            if (animator.get() != null) animator.get().destroy();
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(null);
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get());
            });
            instrumentation.waitForIdleSync();
        }
    }

    @Test public void windowFramesContinueAndFinishWhileMainLooperIsBlocked() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<RecentsAnimation>();
        var moving = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var busy = new AtomicBoolean();
        var framesWhileBusy = new java.util.concurrent.atomic.AtomicInteger();
        var finishedWhileBusy = new AtomicBoolean();
        var host = new RecentsAnimation.Host() {
            @Override public void show(List<Bundle> tasks,
                    kotlin.jvm.functions.Function1<? super Integer, kotlin.Unit> choose,
                    kotlin.jvm.functions.Function0<kotlin.Unit> home) {}
            @Override public Rect cardBounds(int id) { return new Rect(130, 280, 950, 1680); }
            @Override public void progress(float value) {}
            @Override public void hide() {}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback) {}
            @Override public void input(MotionEvent event) {}
            @Override public void returningHome() {}
        };
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity());
            surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(host);
                var motion = new RecentsAnimation(() -> kotlin.Unit.INSTANCE);
                animator.set(motion);
                Bundle task = new Bundle();
                task.putInt("taskId", 42); task.putString("package", "test.app");
                task.putParcelable("leash", copySurface(surface.get()));
                task.putParcelable("bounds", new Rect(0, 0, 1080, 1920));
                task.putParcelable("icon", new Rect(780, 1580, 940, 1740));
                motion.start(95, new Bundle[]{task}, new IRecentsSession.Stub() {
                    @Override public void overviewSettled(long id) {}
                    @Override public void frame(long id, int[] ids, RectF[] bounds, float[] alpha,
                                                float[] radius, float depth, int destination, float overviewTravel, float overviewBlend,
                                                IFrameCommit committed) throws android.os.RemoteException {
                        if (destination == Protocol.GESTURE_HOME) {
                            moving.countDown();
                            if (busy.get()) framesWhileBusy.incrementAndGet();
                        }
                        if (committed != null) committed.committed(id);
                    }
                    @Override public void finish(long id, boolean home) { finished.countDown(); }
                    @Override public void launchTask(long id, int taskId) { fail("Unexpected selection"); }
                });
                motion.progress(95, .53f, Protocol.GESTURE_HOME, 0, 0);
            });
            assertTrue(moving.await(2, TimeUnit.SECONDS));
            instrumentation.runOnMainSync(() -> {
                busy.set(true);
                android.os.SystemClock.sleep(650);
                finishedWhileBusy.set(finished.getCount() == 0);
                busy.set(false);
            });
            assertTrue("Recents surface frames stalled behind ViewRoot", framesWhileBusy.get() >= 6);
            assertTrue("Terminal surface commit waited for the UI looper", finishedWhileBusy.get());
            animator.get().ended(95);
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> {
                if (animator.get() != null) animator.get().destroy();
                RecentsAnimation.Companion.setHost(null);
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get());
            });
            instrumentation.waitForIdleSync();
        }
    }

    @Test public void selectingCardExpandsOnlyThatTaskAndIgnoresLayoutRetargeting() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<RecentsAnimation>();
        var select = new AtomicReference<kotlin.jvm.functions.Function1<? super Integer, kotlin.Unit>>();
        var geometryChanged = new AtomicReference<kotlin.jvm.functions.Function0<kotlin.Unit>>();
        var shifted = new AtomicBoolean();
        var overview = new CountDownLatch(1);
        var endpoint = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var ack = new AtomicReference<IFrameCommit>();
        var error = new AtomicReference<Throwable>();
        var neighborBefore = new AtomicReference<RectF>();
        var host = new RecentsAnimation.Host() {
            @Override public void show(List<Bundle> tasks,
                    kotlin.jvm.functions.Function1<? super Integer, kotlin.Unit> choose,
                    kotlin.jvm.functions.Function0<kotlin.Unit> home) { select.set(choose); }
            @Override public Rect cardBounds(int id) {
                int x = (id == 42 ? 130 : 1210) + (shifted.get() ? 400 : 0);
                return new Rect(x, 280, x + 820, 1680);
            }
            @Override public void progress(float value) {}
            @Override public void hide() {}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback) {
                geometryChanged.set(callback);
            }
            @Override public void input(MotionEvent event) {}
            @Override public void returningHome() {}
        };
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity());
            surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(host);
                var motion = new RecentsAnimation(() -> kotlin.Unit.INSTANCE);
                animator.set(motion);
                Bundle[] tasks = new Bundle[2];
                for (int i = 0; i < tasks.length; i++) {
                    Bundle task = new Bundle();
                    task.putInt("taskId", 42 + i); task.putString("package", "test.app" + i);
                    task.putParcelable("leash", copySurface(surface.get()));
                    task.putParcelable("bounds", new Rect(0, 0, 1080, 1920));
                    tasks[i] = task;
                }
                motion.start(93, tasks, new IRecentsSession.Stub() {
                    @Override public void overviewSettled(long id) {}
                    @Override public void frame(long id, int[] ids, RectF[] bounds, float[] alpha,
                                                float[] radius, float depth, int destination, float overviewTravel, float overviewBlend,
                                                IFrameCommit committed) {
                        if (destination == Protocol.GESTURE_RECENTS) {
                            if (committed != null) try { committed.committed(id); }
                            catch (android.os.RemoteException failure) { error.set(failure); }
                            if (depth == 1f) {
                                neighborBefore.set(new RectF(bounds[0]));
                                overview.countDown();
                            }
                            return;
                        }
                        if (committed == null) return;
                        try {
                            assertEquals(Protocol.GESTURE_CANCEL, destination);
                            assertEquals(new RectF(0, 0, 1080, 1920), bounds[1]);
                            assertEquals(neighborBefore.get(), bounds[0]);
                            assertEquals(0f, alpha[0], 0f);
                            assertEquals(1f, alpha[1], 0f);
                            ack.set(committed);
                        } catch (Throwable failure) { error.set(failure); }
                        endpoint.countDown();
                    }
                    @Override public void finish(long id, boolean home) {
                        error.set(new AssertionError("Selection was confused with HOME/cancel"));
                        finished.countDown();
                    }
                    @Override public void launchTask(long id, int taskId) {
                        if (taskId != 43) error.set(new AssertionError("Wrong task selected"));
                        finished.countDown();
                    }
                });
                motion.progress(93, .53f, Protocol.GESTURE_RECENTS, 0f, .1f);
            });
            assertTrue("Overview failed to settle", overview.await(2, TimeUnit.SECONDS));
            instrumentation.runOnMainSync(() -> {
                select.get().invoke(43);
                shifted.set(true);
                geometryChanged.get().invoke();
            });
            assertTrue("Selected task failed to reach fullscreen", endpoint.await(2, TimeUnit.SECONDS));
            if (error.get() != null) throw new AssertionError(error.get());
            assertEquals(1, finished.getCount());
            ack.get().committed(93);
            assertTrue(finished.await(1, TimeUnit.SECONDS));
            if (error.get() != null) throw new AssertionError(error.get());
            animator.get().ended(93);
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> {
            if (animator.get() != null) animator.get().destroy();
                RecentsAnimation.Companion.setHost(null);
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get());
            });
            instrumentation.waitForIdleSync();
        }
    }

    @Test public void homeReleaseReachesPublishedIconAndWaitsForCompositorCommit() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<RecentsAnimation>();
        var endpoint = new AtomicReference<IFrameCommit>();
        var error = new AtomicReference<Throwable>();
        var submitted = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        Rect icon = new Rect(780, 1580, 940, 1740);
        var host = new RecentsAnimation.Host() {
            @Override public void show(List<Bundle> tasks,
                    kotlin.jvm.functions.Function1<? super Integer, kotlin.Unit> select,
                    kotlin.jvm.functions.Function0<kotlin.Unit> home) {}
            @Override public Rect cardBounds(int id) { return new Rect(130, 280, 950, 1680); }
            @Override public void progress(float value) {}
            @Override public void hide() {}
            @Override public void setOnGeometryChanged(kotlin.jvm.functions.Function0<kotlin.Unit> callback) {}
            @Override public void input(MotionEvent event) {}
            @Override public void returningHome() {}
        };
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity());
            surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(host);
                RecentsAnimation.Companion.setEnvironment(value -> kotlin.Unit.INSTANCE);
                var motion = new RecentsAnimation(() -> kotlin.Unit.INSTANCE);
                animator.set(motion);
                Parcel parcel = Parcel.obtain();
                SurfaceControl copy;
                try {
                    surface.get().getSurfaceControl().writeToParcel(parcel, 0);
                    parcel.setDataPosition(0);
                    copy = SurfaceControl.CREATOR.createFromParcel(parcel);
                } finally { parcel.recycle(); }
                Bundle task = new Bundle();
                task.putInt("taskId", 42); task.putString("package", "test.app");
                task.putParcelable("leash", copy);
                task.putParcelable("bounds", new Rect(0, 0, 1080, 1920));
                task.putParcelable("icon", icon);
                motion.start(91, new Bundle[]{task}, new IRecentsSession.Stub() {
                    @Override public void overviewSettled(long id) {}
                    @Override public void frame(long id, int[] ids, RectF[] bounds, float[] alpha,
                                                float[] radius, float depth, int destination, float overviewTravel, float overviewBlend, IFrameCommit committed) {
                        if (committed == null) return;
                        try {
                            assertArrayEquals(new int[]{42}, ids);
                            assertEquals(new RectF(icon), bounds[0]);
                            assertEquals(0f, alpha[0], 0f);
                            assertEquals(0f, depth, 0f);
                            assertEquals(Protocol.GESTURE_HOME, destination);
                            endpoint.set(committed);
                        } catch (Throwable failure) { error.set(failure); }
                        submitted.countDown();
                    }
                    @Override public void finish(long id, boolean home) {
                        if (!home) error.set(new AssertionError("HOME settled to the app"));
                        finished.countDown();
                    }
                    @Override public void launchTask(long id, int taskId) {
                        error.set(new AssertionError("Unexpected task launch")); finished.countDown();
                    }
                });
                motion.progress(91, .53f, Protocol.GESTURE_HOME, 0f, .1f);
            });
            assertTrue(submitted.await(2, TimeUnit.SECONDS));
            if (error.get() != null) throw new AssertionError(error.get());
            assertEquals("HOME finished before the compositor submitted its endpoint", 1, finished.getCount());
            endpoint.get().committed(91);
            assertTrue(finished.await(1, TimeUnit.SECONDS));
            if (error.get() != null) throw new AssertionError(error.get());
            animator.get().ended(91);
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> {
                if (animator.get() != null) animator.get().destroy();
                RecentsAnimation.Companion.setHost(null);
                RecentsAnimation.Companion.setEnvironment(null);
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get());
            });
            instrumentation.waitForIdleSync();
        }
    }
}
