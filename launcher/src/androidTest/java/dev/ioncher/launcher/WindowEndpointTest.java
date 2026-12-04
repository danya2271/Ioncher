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
