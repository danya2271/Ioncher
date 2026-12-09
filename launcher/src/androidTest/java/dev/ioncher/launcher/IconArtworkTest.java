package dev.ioncher.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.ioncher.bridge.IconArtworkSpec;
import dev.ioncher.launcher.ui.AppIconView;
import dev.ioncher.launcher.ui.IconArtwork;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IconArtworkTest {
    @Test public void samePainterPreservesAdaptiveMaskAndArtworkPixels() {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        for(Drawable source:new Drawable[]{new ColorDrawable(Color.RED),
            new AdaptiveIconDrawable(new ColorDrawable(Color.BLUE),new ColorDrawable(Color.YELLOW))}) {
            source.setBounds(7,8,80,90);Rect original=new Rect(source.getBounds());
            Bitmap image=IconArtwork.INSTANCE.render(source,context.getResources());
            var view=new AppIconView(context,source,false);view.layout(0,0,192,192);
            Bitmap home=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);view.draw(new Canvas(home));
            assertEquals(IconArtworkSpec.SIZE,image.getWidth());assertFalse(image.isMutable());
            assertEquals(Bitmap.Config.ARGB_8888,image.getConfig());assertTrue(image.sameAs(home));
            assertEquals("Worker changed live Drawable bounds",original,source.getBounds());
            image.recycle();home.recycle();
        }
    }
    @Test public void activityArtworkIsNotReplacedByPackageArtwork() {
        var activity=IconArtwork.INSTANCE.render(new ColorDrawable(Color.GREEN));
        var application=IconArtwork.INSTANCE.render(new ColorDrawable(Color.MAGENTA));
        assertEquals(Color.GREEN,activity.getPixel(96,96));assertFalse(activity.sameAs(application));
        activity.recycle();application.recycle();
    }
}
