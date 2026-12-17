package dev.ioncher.launcher;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.IHistorySession;
import dev.ioncher.bridge.ITaskThumbnail;
import dev.ioncher.bridge.Protocol;
import dev.ioncher.bridge.ThumbnailSpec;
import dev.ioncher.launcher.motion.HistoryAnimation;
import dev.ioncher.launcher.motion.RecentsAnimation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryAnimationTest {
    private final FakeHost host = new FakeHost();
    private HistoryAnimation motion;
    private RecentsAnimation.Host previousHost;
    private Function1<? super Float, Unit> previousEnvironment;

    private static final class FakeHost implements HistoryAnimation.Host {
        List<Bundle> tasks = List.of();
        Function1<? super Integer, Unit> select, dismiss;
        Function1<? super List<Integer>, Unit> visible;
        int shown, hidden, thumbnails, removed, frozen;
        float progress;
        @Override public void showHistory(List<Bundle> tasks, Function1<? super Integer, Unit> select,
                Function1<? super Integer, Unit> dismiss, Function0<Unit> home,
                Function1<? super List<Integer>, Unit> visible) {
            this.tasks = tasks; this.select = select; this.dismiss = dismiss; this.visible = visible; shown++;
        }
        @Override public void show(List<Bundle> tasks, Function1<? super Integer, Unit> select,
                Function0<Unit> home) { fail("History must not start live recents"); }
        @Override public Rect cardBounds(int task) { return new Rect(-145, 320, 615, 1600); }
        @Override public void progress(float value) { progress = value; }
        @Override public void hide() { hidden++; }
        @Override public void thumbnail(int task, Bitmap image) { thumbnails++; }
        @Override public void removeTask(int task) { removed++; }
        @Override public void setOnGeometryChanged(Function0<Unit> callback) {}
        @Override public void input(MotionEvent event) {}
        @Override public void returningHome() { frozen++; }
    }

    private static final class Commands extends IHistorySession.Stub {
        final List<Integer> launches = new ArrayList<>(), dismissals = new ArrayList<>();
        final HashMap<Integer, ITaskThumbnail> thumbnails = new HashMap<>();
        int finishes;
        @Override public void finish(long id) { finishes++; }
        @Override public void launchTask(long id, int task, Rect card, float radius) {
            assertEquals(new Rect(-145,320,615,1600),card); assertEquals(0,radius,0);
            launches.add(task);
        }
        @Override public void dismissTask(long id, int task) { dismissals.add(task); }
        @Override public void requestThumbnail(long id, int task, ITaskThumbnail callback) {
            assertNull("Duplicate thumbnail request", thumbnails.put(task, callback));
        }
    }

    private static Bundle task(int id) {
        var task = new Bundle();
        task.putInt("taskId", id); task.putString("package", "test.app");
        task.putParcelable("bounds", new Rect(0, 0, 1080, 1920));
        return task;
    }
    private static void sync(Runnable work) {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(work); instrumentation.waitForIdleSync();
    }
    @Before public void setup() {
        sync(() -> {
            previousHost = RecentsAnimation.Companion.getHost();
            previousEnvironment = RecentsAnimation.Companion.getEnvironment();
            RecentsAnimation.Companion.setHost(host);
            RecentsAnimation.Companion.setEnvironment(null);
            RecentsAnimation.Companion.setActive(false);
            motion = new HistoryAnimation(() -> Unit.INSTANCE);
        });
    }
    @After public void cleanup() {
        sync(() -> motion.close());
        sync(() -> {
            RecentsAnimation.Companion.setHost(previousHost);
            RecentsAnimation.Companion.setEnvironment(previousEnvironment);
            RecentsAnimation.Companion.setActive(false);
        });
    }

    @Test public void emptyHistoryRemainsOrdinaryHomeAndClosesExactlyOnce() {
        var commands = new Commands();
        sync(() -> motion.start(1, new Bundle[0], commands));
        sync(() -> motion.progress(1, 1f, Protocol.GESTURE_DRAG));
        sync(() -> {
            assertTrue(HistoryAnimation.Companion.getActive());
            assertFalse(RecentsAnimation.Companion.getActive());
            assertEquals(1, host.shown); assertTrue(host.tasks.isEmpty());
            assertEquals(1f, host.progress, 0f);
            motion.close(); motion.close();
        });
        sync(() -> {
            assertFalse(HistoryAnimation.Companion.getActive());
            assertEquals(1, commands.finishes); assertEquals(1, host.hidden);
        });
    }
    @Test public void systemHomeExitsAlreadySettledHistory() throws Exception {
        var commands = new Commands();
        sync(() -> motion.start(17, new Bundle[]{task(4)}, commands));
        sync(() -> motion.progress(17, 1f, Protocol.GESTURE_RECENTS));
        Thread.sleep(400);
        sync(() -> assertTrue(HistoryAnimation.Companion.getActive()));
        sync(() -> motion.progress(17, 1f, Protocol.GESTURE_HOME));
        Thread.sleep(400);
        sync(() -> {
            assertFalse(HistoryAnimation.Companion.getActive());
            assertEquals(1, commands.finishes);
            assertTrue(commands.launches.isEmpty());
        });
    }

    @Test public void transparentExitWaitsForDrawAndLateAckCannotCloseNewHistory() throws Exception {
        var previous = HistoryAnimation.Companion.getExitFrame();
        var frames = new java.util.concurrent.LinkedBlockingQueue<Function0<Unit>>();
        var first = new Commands(); var next = new Commands();
        try {
            sync(() -> HistoryAnimation.Companion.setExitFrame(callback -> {
                frames.add(callback); return Unit.INSTANCE;
            }));
            sync(() -> motion.show(21, new Bundle[]{task(42)}, first, true));
            sync(() -> motion.progress(21, 1, Protocol.GESTURE_HOME));
            var old = frames.poll(2, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(old);
            sync(() -> {
                assertEquals(0f, host.progress, 0f);
                assertEquals(0, host.hidden); assertEquals(0, first.finishes);
                host.select.invoke(42); assertTrue(first.launches.isEmpty());
                motion.show(22, new Bundle[]{task(43)}, next, true);
                old.invoke();
                assertEquals(1, first.finishes); assertEquals(0, next.finishes);
                assertTrue(HistoryAnimation.Companion.getActive());
            });
            sync(() -> motion.progress(22, 1, Protocol.GESTURE_HOME));
            var current = frames.poll(2, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(current);
            sync(() -> {
                current.invoke(); current.invoke();
                assertEquals(1, next.finishes); assertFalse(HistoryAnimation.Companion.getActive());
            });
        } finally { sync(() -> HistoryAnimation.Companion.setExitFrame(previous)); }
    }

    @Test public void selectionIsCatalogueBoundAndOnlyOneLaunchCanBePending() {
        var commands = new Commands();
        sync(() -> motion.start(2, new Bundle[]{task(42), task(43)}, commands));
        sync(() -> host.dismiss.invoke(43));
        sync(() -> motion.removed(2, 43));
        sync(() -> {
            host.select.invoke(99); host.select.invoke(43);
            host.select.invoke(42); host.select.invoke(42); host.dismiss.invoke(42);
            assertEquals(List.of(42), commands.launches);
            assertEquals(1,host.frozen);
            assertEquals("Overview hidden before the app covered it",0,host.hidden);
            assertEquals(List.of(43), commands.dismissals);
            assertEquals(1, host.removed);
        });
        sync(() -> motion.ended(2));
        sync(() -> {
            assertFalse(HistoryAnimation.Companion.getActive());
            assertEquals(0, commands.finishes);
        });
    }

    @Test public void thumbnailsAreLazyBoundedAndLateGenerationsCannotUpdateNewUi() throws Exception {
        var old = new Commands();
        var current = new Commands();
        sync(() -> motion.start(3, new Bundle[]{task(42), task(43)}, old));
        sync(() -> {
            host.visible.invoke(List.of(42, 43, 99, 42));
            host.visible.invoke(List.of(42, 43));
            assertEquals(2, old.thumbnails.size());
        });
        sync(() -> motion.start(4, new Bundle[]{task(42)}, current));
        old.thumbnails.get(42).thumbnail(3, 42, null);
        sync(() -> {
            assertEquals(0, host.thumbnails);
            host.visible.invoke(List.of(42));
        });
        current.thumbnails.get(42).thumbnail(4, 42, null);
        sync(() -> assertEquals(1, host.thumbnails));
        var oversized = Bitmap.createBitmap(ThumbnailSpec.MAX_EDGE + 1, 1, Bitmap.Config.ARGB_8888);
        try {
            assertThrows(IllegalArgumentException.class, () -> current.thumbnails.get(42).thumbnail(4, 42, oversized));
            assertThrows(IllegalArgumentException.class, () -> current.thumbnails.get(42).thumbnail(4, 43, null));
        } finally { oversized.recycle(); }
        sync(() -> motion.removed(4, 42));
        current.thumbnails.get(42).thumbnail(4, 42, null);
        sync(() -> assertEquals(1, host.thumbnails));
    }

    @Test public void liveRecentsRefusesHistoryWithoutTakingAnotherSession() {
        var commands = new Commands();
        sync(() -> {
            RecentsAnimation.Companion.setActive(true);
            motion.start(5, new Bundle[]{task(42)}, commands);
        });
        sync(() -> {
            assertFalse(HistoryAnimation.Companion.getActive());
            assertEquals(0, host.shown); assertEquals(1, commands.finishes);
        });
    }
    @Test public void highResolutionSnapshotUsesSharedMemoryAndIsAcceptedWithoutInlinePixelCopy() throws Exception {
        var commands = new Commands();
        sync(() -> motion.start(20, new Bundle[]{task(42)}, commands));
        sync(() -> host.visible.invoke(List.of(42)));
        var mutable = Bitmap.createBitmap(900, 1800, Bitmap.Config.ARGB_8888);
        mutable.eraseColor(0xff5599cc);
        Bitmap shared = mutable.asShared();
        var parcel = android.os.Parcel.obtain();
        Bitmap received = null;
        try {
            shared.writeToParcel(parcel, 0);
            assertTrue("Pixels sent inline through Binder", parcel.dataSize() < 65536);
            parcel.setDataPosition(0);
            received = Bitmap.CREATOR.createFromParcel(parcel);
            assertFalse(received.isMutable());
            assertEquals(900, received.getWidth()); assertEquals(1800, received.getHeight());
            assertEquals(0xff5599cc, received.getPixel(450, 900));
            commands.thumbnails.get(42).thumbnail(20, 42, received);
            sync(() -> assertEquals(1, host.thumbnails));
            assertThrows(IllegalArgumentException.class, () -> commands.thumbnails.get(42).thumbnail(20, 42, mutable));
        } finally {
            if (received != null) received.recycle();
            parcel.recycle(); shared.recycle(); mutable.recycle();
        }
    }
}
