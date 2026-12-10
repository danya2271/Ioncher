package dev.ioncher.hook;

import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.SurfaceControl;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WallpaperMirrorTest {
    private static final Rect VIEWPORT = new Rect(0, 0, 1080, 1920);

    @Test public void oneLayerIsCreatedOffShellAndReusedUntilWallpaperChanges() throws Exception {
        HandlerThread thread = new HandlerThread("MirrorWorkerTest");
        thread.start();
        Handler worker = new Handler(thread.getLooper());
        var creates = new AtomicInteger();
        var created = new AtomicReference<SurfaceControl>();
        var owner = new AtomicReference<Looper>();
        var cache = new WallpaperMirror(worker, () -> {
            creates.incrementAndGet();
            owner.set(Looper.myLooper());
            var surface = new SurfaceControl.Builder().setName("Test wallpaper mirror").build();
            created.set(surface);
            return surface;
        });
        var parent = new SurfaceControl.Builder().setName("Test wallpaper parent").build();
        try {
            assertNull(cache.acquire());
            cache.enabled(true);
            barrier(worker);
            assertSame(thread.getLooper(), owner.get());
            var first = created.get();
            try (var lease = cache.acquire(); var tx = new SurfaceControl.Transaction()) {
                assertNotNull(lease);
                assertNull(cache.acquire());
                assertTrue(lease.attach(tx, parent, -1, VIEWPORT, 0f));
                for (int i = 0; i <= 30; i++) assertTrue(lease.frame(tx, VIEWPORT, .4f * i / 30f));
                tx.apply();
            }
            try (var lease = cache.acquire(); var tx = new SurfaceControl.Transaction()) {
                assertNotNull(lease);
                assertEquals(1, creates.get());
                cache.invalidate();
                assertFalse(lease.frame(tx, VIEWPORT, .2f));
                tx.apply();
                assertNull(cache.acquire());
            }
            assertFalse(first.isValid());
            barrier(worker);
            assertEquals(2, creates.get());
            try (var lease = cache.acquire()) {
                assertNotNull(lease);
                cache.enabled(false);
            }
            assertFalse(created.get().isValid());
            assertNull(cache.acquire());
            barrier(worker);
            assertEquals(2, creates.get());
        } finally {
            cache.enabled(false);
            parent.release();
            thread.quitSafely();
            thread.join(2000);
        }
    }

    private static void barrier(Handler worker) throws InterruptedException {
        var drained = new CountDownLatch(1);
        assertTrue(worker.post(drained::countDown));
        assertTrue(drained.await(2, TimeUnit.SECONDS));
    }
}
