package dev.ioncher.launcher;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.IFrameCommit;
import dev.ioncher.bridge.IHistorySession;
import dev.ioncher.bridge.IRecentsSession;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.launcher.motion.HistoryAnimation;
import dev.ioncher.launcher.motion.RecentsAnimation;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OverviewHandoffTest {
    @Test public void missingPreviewFrameRecoversWithoutFadingTheLiveTask() throws Exception {
        runHandoff(false);
    }

    @Test public void lostSurfaceCommitRecoversAndIgnoresLateAcknowledgement() throws Exception {
        runHandoff(true);
    }

    private static void runHandoff(boolean drawn) throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var previousHost = RecentsAnimation.Companion.getHost();
        var previousBackdrop = RecentsAnimation.Companion.getOverviewBackdrop();
        var preview = new Preview();
        var finished = new CountDownLatch(1);
        var blended = new AtomicInteger();
        var travelFrames = new AtomicInteger();
        var lastTravel = new AtomicReference<>(0f);
        var invalidTravel = new AtomicInteger();
        var adopted = new AtomicInteger();
        var endpoint = new AtomicReference<IFrameCommit>();
        var finishes = new AtomicInteger();
        var toHome = new AtomicReference<Boolean>();
        var motion = new RecentsAnimation(() -> Unit.INSTANCE);
        var catalogue = new IHistorySession.Default();
        var meta = new Bundle();
        meta.putInt("taskId", 42);
        meta.putParcelable("bounds", new Rect(0, 0, 1080, 1920));
        meta.putBoolean("live", true);
        var live = new Bundle(meta);
        live.putParcelable("leash", new SurfaceControl.Builder().setName("Overview fixture").build());
        try {
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(preview);
                RecentsAnimation.Companion.setOverviewBackdrop(null);
            });
            motion.start(904, new Bundle[]{live}, new IRecentsSession.Stub() {
                @Override public void frame(long id, int[] tasks, RectF[] bounds, float[] alpha,
                                            float[] radius, float depth, int target, float travel, float blend, IFrameCommit commit) {
                    if (target == Protocol.GESTURE_RECENTS) {
                        float previous = lastTravel.getAndSet(travel);
                        if (travel + .000001f < previous || (blend > 0f && travel != 1f))
                            invalidTravel.incrementAndGet();
                        if (travel > 0f && travel < 1f) travelFrames.incrementAndGet();
                    } else if (travel != 0f) invalidTravel.incrementAndGet();
                    if (blend > 0 || (target == Protocol.GESTURE_RECENTS && alpha[0] != 1f))
                        blended.incrementAndGet();
                    if (commit != null) endpoint.set(commit);
                }
                @Override public void overviewSettled(long id) { adopted.incrementAndGet(); }
                @Override public void finish(long id, boolean home) {
                    toHome.set(home);
                    finishes.incrementAndGet();
                    finished.countDown();
                }
                @Override public void launchTask(long id, int task) { fail("Unexpected task launch"); }
            });
            motion.catalogue(904, new Bundle[]{meta}, catalogue);
            motion.progress(904, .45f, Protocol.GESTURE_RECENTS, 0f, 0f);
            assertTrue("Overview did not request the replacement frame", preview.waiting.await(2, TimeUnit.SECONDS));
            assertTrue("Wallpaper must move while the live task settles", travelFrames.get() > 0);
            assertEquals("Wallpaper must be settled before the snapshot draws", 1f, lastTravel.get(), 0f);
            assertEquals(0, blended.get());
            assertNull(endpoint.get());
            assertEquals(1, finished.getCount());
            instrumentation.runOnMainSync(() -> preview.submitted.invoke(drawn));
            assertTrue("Missing acknowledgement did not recover", finished.await(2, TimeUnit.SECONDS));
            assertEquals(Boolean.FALSE, toHome.get());
            if (drawn) {
                assertTrue(blended.get() > 0);
                assertNotNull(endpoint.get());
                endpoint.get().committed(904);
            } else {
                assertEquals(0, blended.get());
                assertNull(endpoint.get());
            }
        } finally {
            motion.destroy();
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                RecentsAnimation.Companion.setHost(previousHost);
                RecentsAnimation.Companion.setOverviewBackdrop(previousBackdrop);
            });
        }
        assertEquals(1, finishes.get());
        assertEquals(0, adopted.get());
        assertEquals("Wallpaper travel regressed or changed during the blend", 0, invalidTravel.get());
    }

    private static final class Preview implements HistoryAnimation.Host, RecentsAnimation.PreviewHost {
        final CountDownLatch waiting = new CountDownLatch(1);
        Function1<? super Boolean, Unit> submitted;
        @Override public void previewFrameSubmitted(Function1<? super Boolean, Unit> callback) {
            submitted = callback;
            waiting.countDown();
        }
        @Override public Rect cardBounds(int taskId) { return new Rect(170, 320, 910, 1636); }
        @Override public Float cardRadius(int taskId) { return 72f; }
        @Override public void showLivePreviews() {}
        @Override public void hideLivePreviews() {}
        @Override public void show(List<Bundle> tasks, Function1<? super Integer, Unit> select, Function0<Unit> home) {}
        @Override public void showHistory(List<Bundle> tasks, Function1<? super Integer, Unit> select,
                                          Function1<? super Integer, Unit> dismiss, Function0<Unit> home,
                                          Function1<? super List<Integer>, Unit> visible) {}
        @Override public void adoptHistory(List<Bundle> tasks, Function1<? super Integer, Unit> select,
                                           Function1<? super Integer, Unit> dismiss, Function0<Unit> home,
                                           Function1<? super List<Integer>, Unit> visible) {}
        @Override public void progress(float value) {}
        @Override public void setOnGeometryChanged(Function0<Unit> listener) {}
        @Override public void hide() {}
        @Override public void input(MotionEvent event) {}
        @Override public void returningHome() {}
        @Override public void thumbnail(int taskId, Bitmap image) {}
        @Override public void removeTask(int taskId) {}
    }
}
