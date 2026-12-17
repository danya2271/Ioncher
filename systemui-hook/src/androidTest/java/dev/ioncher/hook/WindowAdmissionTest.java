package dev.ioncher.hook;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.Protocol;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WindowAdmissionTest {
    private HomeTransitionController controller() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var main = new Handler(Looper.getMainLooper());
        return new HomeTransitionController(context, main,
            new BridgeClient(context, main, main, "test (not connected)"));
    }
    @Test public void noClientOrLifecycleNeverClaimsOrMutatesArguments() {
        var controller = controller();
        Object[] args = {new Object(), new Object()};
        Object[] original = args.clone();
        assertFalse(controller.tryStart(null, args));
        controller.ready();
        assertFalse(controller.tryStart(null, args));
        assertArrayEquals(original, args);
        assertFalse(controller.prepareLaunch("dev.example/dev.example.Main",
            Process.myUserHandle(), new Rect(10, 20, 110, 120), SystemClock.uptimeMillis()));
    }
    @Test public void launchRejectsMalformedStaleAndUnboundedInputs() {
        var controller = controller();
        long now = SystemClock.uptimeMillis();
        assertThrows(IllegalArgumentException.class, () -> controller.prepareLaunch(
            "invalid", Process.myUserHandle(), new Rect(10, 20, 110, 120), now));
        assertThrows(IllegalArgumentException.class, () -> controller.prepareLaunch(
            "dev.example/.Main", Process.myUserHandle(), new Rect(), now));
        assertThrows(IllegalArgumentException.class, () -> controller.prepareLaunch(
            "dev.example/.Main", Process.myUserHandle(), new Rect(-1, 0, 100, 100), now));
        assertThrows(IllegalArgumentException.class, () -> controller.prepareLaunch(
            "dev.example/.Main", Process.myUserHandle(), new Rect(0, 0, 100, 100), now - 2000));
        assertThrows(IllegalArgumentException.class, () -> controller.prepareLaunch(
            "dev.example/.Main", null, new Rect(0, 0, 100, 100), now));
    }
    @Test public void overviewGeometryIsBoundedButAllowsAnExposedSideCard() {
        var card = new Rect(-132,306,562,1539);
        HomeTransitionController.validateOverview(card,69);
        var selection = new HistoryOverview.Selection(42,card,69);
        card.offset(500,500);
        assertEquals(new Rect(-132,306,562,1539),selection.card());
        assertFalse(controller().prepareOverview(42,"test.app",selection.card(),69,()->fail("Disconnected request queued")));
        for (Rect bad : new Rect[]{new Rect(),new Rect(-16385,0,100,200),new Rect(0,0,17000,200)})
            assertThrows(IllegalArgumentException.class,()->HomeTransitionController.validateOverview(bad,0));
        for (float bad : new float[]{Float.NaN,Float.POSITIVE_INFINITY,-1,4000})
            assertThrows(IllegalArgumentException.class,()->HomeTransitionController.validateOverview(selection.card(),bad));
    }
    @Test public void targetsAreBoundedCopiedAndReplacedAtomically() throws Exception {
        var controller = controller();
        Rect input = new Rect(10, 20, 110, 120);
        controller.setHomeTargets(new String[]{"dev.example/.Main"}, new Rect[]{input});
        input.offset(1000, 1000);
        Field field = HomeTransitionController.class.getDeclaredField("targets");
        field.setAccessible(true);
        Map<?, ?> targets = (Map<?, ?>) field.get(controller);
        assertEquals(new Rect(10, 20, 110, 120), targets.get("dev.example"));
        assertThrows(IllegalArgumentException.class, () -> controller.setHomeTargets(
            new String[]{"dev.example/.Main"}, new Rect[]{new Rect()}));
        assertSame(targets, field.get(controller));
        assertThrows(IllegalArgumentException.class, () ->
            controller.setHomeTargets(new String[129], new Rect[129]));
        assertThrows(IllegalArgumentException.class, () ->
            controller.setHomeTargets(new String[0], new Rect[1]));
        controller.clearTargets();
        assertTrue(((Map<?, ?>) field.get(controller)).isEmpty());
    }
    @Test public void exactArtworkIsCopiedBoundedAndClearedWithTheBridge() throws Exception {
        var controller=controller();
        var mutable=android.graphics.Bitmap.createBitmap(192,192,android.graphics.Bitmap.Config.ARGB_8888);
        mutable.eraseColor(android.graphics.Color.GREEN);
        var image=mutable.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
        controller.setHomeIconArtwork("test.alias/.Launcher",image);
        image.recycle();
        assertEquals(android.graphics.Color.GREEN,controller.iconArtwork("test.alias").getPixel(96,96));
        assertFalse(controller.iconArtwork("test.alias").isMutable());
        assertThrows(IllegalArgumentException.class,()->controller.setHomeIconArtwork("test.alias/.Launcher",mutable));
        assertThrows(IllegalArgumentException.class,()->controller.setHomeIconArtwork("bad",null));
        var wrong=android.graphics.Bitmap.createBitmap(256,256,android.graphics.Bitmap.Config.ARGB_8888).copy(android.graphics.Bitmap.Config.ARGB_8888,false);
        assertThrows(IllegalArgumentException.class,()->controller.setHomeIconArtwork("test.alias/.Launcher",wrong));
        controller.clearTargets();assertNull(controller.iconArtwork("test.alias"));
        mutable.recycle();wrong.recycle();
    }
    @Test public void frameRejectsNanInfinityAndOversizedCoordinates() {
        var bounds = new android.graphics.RectF(10, 20, 110, 220);
        SurfaceFrames.validate(bounds, 1, .5f, 24);
        assertThrows(IllegalArgumentException.class, () ->
            SurfaceFrames.validate(new android.graphics.RectF(Float.NaN, 0, 100, 100), 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
            SurfaceFrames.validate(new android.graphics.RectF(0, 0, Float.POSITIVE_INFINITY, 100), 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
            SurfaceFrames.validate(new android.graphics.RectF(-40000, 0, 100, 100), 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validate(bounds, 2, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validate(bounds, 1, Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validate(bounds, 1, 0, 5000));
    }
    @Test public void overviewRejectsInvalidTravelAndBlendBeforeArrival() {
        int recents = Protocol.GESTURE_RECENTS;
        SurfaceFrames.validateOverview(recents, 0f, 0f);
        SurfaceFrames.validateOverview(recents, .4f, 0f);
        SurfaceFrames.validateOverview(recents, 1f, .25f);
        SurfaceFrames.validateOverview(recents, 1f, 1f);
        SurfaceFrames.validateOverview(Protocol.GESTURE_HOME, 0f, 0f);
        for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1f, 1.01f}) {
            assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validateOverview(recents, invalid, 0f));
            assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validateOverview(recents, 1f, invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validateOverview(recents, .75f, .25f));
        assertThrows(IllegalArgumentException.class, () -> SurfaceFrames.validateOverview(Protocol.GESTURE_HOME, .25f, 0f));
    }

}
