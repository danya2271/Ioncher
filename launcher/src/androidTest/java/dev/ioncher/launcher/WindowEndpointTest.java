package dev.ioncher.launcher;

import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Parcel;
import android.view.SurfaceControl;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.ITransitionFinish;
import dev.ioncher.launcher.motion.HomeSurfaceAnimator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WindowEndpointTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);
    private SurfaceControl copy(SurfaceView view) {
        Parcel parcel = Parcel.obtain();
        try {
            view.getSurfaceControl().writeToParcel(parcel, 0); parcel.setDataPosition(0);
            return SurfaceControl.CREATOR.createFromParcel(parcel);
        } finally { parcel.recycle(); }
    }
    @Test public void rapidRetargetDuringEndpointCommitWaitNeverDropsTheNextAnimation() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var view = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<HomeSurfaceAnimator>();
        var endpoint = new AtomicReference<IFrameCommit>();
        var endpointReached = new CountDownLatch(1);
        var restarted = new CountDownLatch(1);
        var completed = new CountDownLatch(1);
        var reversed = new java.util.concurrent.atomic.AtomicBoolean();
        var failure = new AtomicReference<Throwable>();
        Rect source = new Rect(0, 0, 1080, 2400), icon = new Rect(60, 1900, 200, 2040);
        instrumentation.runOnMainSync(() -> {
            var surface = new SurfaceView(activity.getActivity()); view.set(surface);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(surface, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            var motion = new HomeSurfaceAnimator(() -> kotlin.Unit.INSTANCE); animator.set(motion);
            motion.start(801, copy(view.get()), source, icon, "test.reversal", false,
                new ITransitionFinish.Stub() {
                    @Override public void frame(long id, RectF bounds, float alpha, float depth,
                            float radius, IFrameCommit ack) {
                        if (ack != null && !reversed.get()) {
                            endpoint.set(ack); endpointReached.countDown();
                            // Queue the retarget before the old commit timeout. The next sample
                            // must leave the icon even while the old compositor ack is pending.
                            reversed.set(true); motion.retarget(id, true);
                        } else if (reversed.get()) {
                            if (bounds.width() > icon.width() + 10) restarted.countDown();
                            if (ack != null) try { ack.committed(id); }
                            catch (android.os.RemoteException error) { failure.set(error); }
                        }
                    }
                    @Override public void finish(long id) { completed.countDown(); }
                }, 42);
            assertTrue(endpointReached.await(2, TimeUnit.SECONDS));
            assertTrue("Retarget was dropped while waiting for the previous endpoint commit",
                restarted.await(1, TimeUnit.SECONDS));
            // A delayed ack from the cancelled endpoint must not finish the new animation.
            endpoint.get().committed(801);
            assertEquals("Stale endpoint finished the reversed animation", 1, completed.getCount());
            assertTrue(completed.await(2, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError(failure.get());
        } finally {
            if (animator.get() != null) animator.get().destroy();
            instrumentation.runOnMainSync(() ->
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(view.get()));
        }
    }
    @Test public void independentWindowsOverlapAndReversalBeginsAtLastPresentedPose() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<HomeSurfaceAnimator>();
        var last = new AtomicReference<RectF>();
        var failure = new AtomicReference<Throwable>();
        var first = new CountDownLatch(1);
        var reversed = new CountDownLatch(1);
        var parallel = new CountDownLatch(1);
        var endpoints = new CountDownLatch(2);
        var firstFinish = new CountDownLatch(1);
        var otherFinish = new CountDownLatch(1);
        var finalFinish = new CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity());
            surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        Rect source = new Rect(0, 0, 1080, 2400), icon = new Rect(60, 1900, 200, 2040);
        try {
            instrumentation.runOnMainSync(() -> {
                var motion = new HomeSurfaceAnimator(() -> kotlin.Unit.INSTANCE);
                animator.set(motion);
                motion.start(501, copy(surface.get()), source, icon, "test.a", true,
                    new ITransitionFinish.Stub() {
                        @Override public void frame(long id, RectF b, float a, float d, float r, IFrameCommit ack) {
                            last.set(new RectF(b));
                            if (b.width() > 300) first.countDown();
                        }
                        @Override public void finish(long id) { firstFinish.countDown(); }
                    }, 1);
            });
            assertTrue(first.await(2, TimeUnit.SECONDS));
            animator.get().start(502, copy(surface.get()), source, icon, "test.b", true,
                new ITransitionFinish.Stub() {
                    @Override public void frame(long id, RectF b, float a, float d, float r, IFrameCommit ack) {
                        parallel.countDown();
                        if (ack != null) {
                            endpoints.countDown();
                            try { ack.committed(id); } catch (android.os.RemoteException e) { failure.set(e); }
                        }
                    }
                    @Override public void finish(long id) { otherFinish.countDown(); }
                }, 2);
            assertTrue(parallel.await(1, TimeUnit.SECONDS));
            assertEquals("Unrelated app cancelled first animation", 1, firstFinish.getCount());
            animator.get().start(503, copy(surface.get()), source, icon, "test.a", false,
                new ITransitionFinish.Stub() {
                    @Override public void frame(long id, RectF b, float a, float d, float r, IFrameCommit ack) {
                        if (reversed.getCount() != 0) {
                            // Last can advance until the queued start is handled; compare to last.
                            if (!b.equals(last.get())) failure.set(new AssertionError("Reverse jumped to fullscreen/icon"));
                            reversed.countDown();
                        }
                        if (ack != null) {
                            endpoints.countDown();
                            try { ack.committed(id); } catch (android.os.RemoteException e) { failure.set(e); }
                        }
                    }
                    @Override public void finish(long id) { finalFinish.countDown(); }
                }, 1);
            assertTrue(reversed.await(1, TimeUnit.SECONDS));
            assertTrue(firstFinish.await(1, TimeUnit.SECONDS));
            assertTrue(endpoints.await(3, TimeUnit.SECONDS));
            assertTrue(otherFinish.await(1, TimeUnit.SECONDS));
            assertTrue(finalFinish.await(1, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError(failure.get());
        } finally {
            if (animator.get() != null) animator.get().destroy();
            instrumentation.runOnMainSync(() ->
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get()));
        }
    }

    @Test public void returnReachesExactIconAndWaitsForSystemUiCommit() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var surface = new AtomicReference<SurfaceView>();
        var animator = new AtomicReference<HomeSurfaceAnimator>();
        var endpoint = new AtomicReference<IFrameCommit>();
        var submitted = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        // Dock icon can be below the app's non-edge-to-edge content bounds.
        Rect icon = new Rect(240, 1780, 360, 1900);
        instrumentation.runOnMainSync(() -> {
            var view = new SurfaceView(activity.getActivity());
            surface.set(view);
            ((FrameLayout) activity.getActivity().findViewById(android.R.id.content))
                .addView(view, new FrameLayout.LayoutParams(2, 2));
        });
        instrumentation.waitForIdleSync();
        try {
            instrumentation.runOnMainSync(() -> {
                HomeSurfaceAnimator.Companion.setEnvironment(depth -> kotlin.Unit.INSTANCE);
                HomeSurfaceAnimator motion = new HomeSurfaceAnimator(() -> kotlin.Unit.INSTANCE);
                animator.set(motion);
                Parcel parcel = Parcel.obtain();
                SurfaceControl copy;
                try {
                    surface.get().getSurfaceControl().writeToParcel(parcel, 0);
                    parcel.setDataPosition(0);
                    copy = SurfaceControl.CREATOR.createFromParcel(parcel);
                } finally { parcel.recycle(); }
                motion.start(71, copy, new Rect(0, 96, 1080, 1740), icon, "test.app", false,
                    new ITransitionFinish.Stub() {
                        @Override public void frame(long id, RectF bounds, float alpha, float depth,
                                                    float radius, IFrameCommit committed) {
                            if (committed == null) return;
                            assertEquals(new RectF(icon), bounds);
                            assertEquals(0f, alpha, 0f);
                            assertEquals(0f, depth, 0f);
                            endpoint.set(committed);
                            submitted.countDown();
                        }
                        @Override public void finish(long id) { finished.countDown(); }
                    });
            });
            assertTrue(submitted.await(2, TimeUnit.SECONDS));
            assertEquals("Timer completed before the SystemUI transaction committed", 1, finished.getCount());
            endpoint.get().committed(71);
            assertTrue("Compositor commit failed to release Shell", finished.await(1, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
        } finally {
            if (animator.get() != null) animator.get().destroy();
            instrumentation.runOnMainSync(() ->
                ((FrameLayout) activity.getActivity().findViewById(android.R.id.content)).removeView(surface.get()));
        }
    }
}
