package dev.ioncher.launcher;

import android.app.Dialog;
import android.view.WindowManager;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.launcher.ui.HistoryBackdrop;
import dev.ioncher.launcher.ui.RecentsPanel;
import java.lang.reflect.Field;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryBackdropTest {
    @Rule public ActivityTestRule<HomeActivity> activity=new ActivityTestRule<>(HomeActivity.class);
    @Test public void homeOverviewUsesSystemBlurAndRestoresParentAndInputAfterExit() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            FrameLayout parent=activity.getActivity().findViewById(android.R.id.content);
            RecentsPanel panel=new RecentsPanel(activity.getActivity());
            parent.addView(panel,new FrameLayout.LayoutParams(-1,-1));
            HistoryBackdrop backdrop=new HistoryBackdrop(activity.getActivity(),parent,panel);
            try{
                Field field=HistoryBackdrop.class.getDeclaredField("dialog");field.setAccessible(true);
                for(int n=0;n<5;n++){
                    backdrop.show();backdrop.show();backdrop.progress(1);
                    Dialog window=(Dialog)field.get(backdrop);assertNotNull(window);assertTrue(window.isShowing());
                    assertNotSame(parent,panel.getParent());
                    var attributes=window.getWindow().getAttributes();
                    assertTrue((attributes.flags&WindowManager.LayoutParams.FLAG_BLUR_BEHIND)!=0);
                    assertTrue(attributes.getBlurBehindRadius()>0);
                    backdrop.returningHome();
                    assertTrue((window.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)!=0);
                    backdrop.progress(0);assertEquals(0,window.getWindow().getAttributes().getBlurBehindRadius());
                    backdrop.hide();backdrop.hide();assertNull(field.get(backdrop));
                    assertSame(parent,panel.getParent());assertFalse(window.isShowing());
                }
            }catch(Exception e){throw new AssertionError(e);}
            finally{backdrop.hide();parent.removeView(panel);}
        });
    }
}
