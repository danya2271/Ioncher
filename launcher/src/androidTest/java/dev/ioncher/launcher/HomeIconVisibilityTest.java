package dev.ioncher.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.IHomeIconsReady;
import dev.ioncher.launcher.motion.HomeIconVisibility;
import dev.ioncher.launcher.ui.AppIconView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HomeIconVisibilityTest {
    @Rule public ActivityTestRule<HomeActivity> activity=new ActivityTestRule<>(HomeActivity.class);
    private final HomeIconVisibility visibility=HomeIconVisibility.INSTANCE;
    private final List<Set<String>> states=new ArrayList<>();
    private FrameLayout root;
    private AppIconView icon;
    private kotlin.jvm.functions.Function1<Set<String>,kotlin.Unit> changed;
    private void main(Runnable work) { InstrumentationRegistry.getInstrumentation().runOnMainSync(work); }
    private void drain() { InstrumentationRegistry.getInstrumentation().waitForIdleSync(); }
    private void bind() {
        main(()->{
            root=new FrameLayout(activity.getActivity());
            icon=new AppIconView(activity.getActivity(),new ColorDrawable(Color.RED),false);
            root.addView(icon,new FrameLayout.LayoutParams(64,64));
            ((FrameLayout)activity.getActivity().findViewById(android.R.id.content)).addView(root,new FrameLayout.LayoutParams(160,160));
            changed=hidden->{states.add(hidden);icon.setTransitionHidden(hidden.contains("test.video"));return kotlin.Unit.INSTANCE;};
            visibility.bind(root, changed);
        });
        drain();
    }
    private IHomeIconsReady ack(CountDownLatch ready) {
        return new IHomeIconsReady.Stub(){@Override public void ready(long id){ready.countDown();}};
    }
    private void clear() {
        visibility.clear();drain();
        main(()->{visibility.unbind(root);((FrameLayout)root.getParent()).removeView(root);});
    }
    private void drawn(boolean hidden) {
        main(()->{
            assertEquals(hidden,icon.getTransitionHidden());
            assertEquals(View.VISIBLE,icon.getVisibility());assertEquals(1f,icon.getAlpha(),0);
            Rect bounds=new Rect();assertTrue("Hiding lost launch/return geometry",icon.getGlobalVisibleRect(bounds));
            Bitmap image=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
            icon.draw(new Canvas(image));
            assertEquals(hidden?Color.TRANSPARENT:Color.RED,image.getPixel(32,32));image.recycle();
        });
    }
    @Test public void hiddenFrameCommitsBeforeReadyAndReleaseRestoresArtwork() throws Exception {
        bind();
        try {
            drawn(false);
            CountDownLatch ready=new CountDownLatch(1);
            visibility.state(41,false,new String[]{"test.video"},ack(ready));
            assertTrue("No icon-free HOME commit",ready.await(2,TimeUnit.SECONDS));
            drawn(true);
            visibility.state(41,false,new String[0],null);drain();drawn(false);
        } finally {clear();}
    }
    @Test public void revealReadinessFollowsAnIconBearingFrameNotAnEmptyLease() throws Exception {
        bind();
        try {
            CountDownLatch hidden=new CountDownLatch(1),revealed=new CountDownLatch(1);
            visibility.state(90,false,new String[]{"test.video"},ack(hidden));
            assertTrue(hidden.await(2,TimeUnit.SECONDS));drawn(true);
            visibility.state(90,false,new String[0],new IHomeIconsReady.Stub(){
                @Override public void ready(long id){
                    assertFalse("Reveal ack retained an icon-hiding lease",icon.getTransitionHidden());
                    revealed.countDown();
                }
            });
            assertTrue("No icon-bearing HOME frame submitted",revealed.await(2,TimeUnit.SECONDS));drawn(false);
            main(visibility::refresh);drain();drawn(false);
        } finally {clear();}
    }
    @Test public void overlappingWindowAndRecentsIdsCannotUnhideEachOther() throws Exception {
        bind();
        try {
            CountDownLatch one=new CountDownLatch(1),two=new CountDownLatch(1);
            visibility.state(42,false,new String[]{"test.video"},ack(one));
            assertTrue(one.await(2,TimeUnit.SECONDS));
            visibility.state(42,true,new String[]{"test.video"},ack(two));
            assertTrue(two.await(2,TimeUnit.SECONDS));
            visibility.state(42,false,new String[0],null);drain();drawn(true);
            visibility.state(43,false,new String[]{"test.video"},ack(new CountDownLatch(1)));drain();
            visibility.state(42,true,new String[0],null);drain();drawn(true);
            visibility.state(42,false,new String[0],null);drain();drawn(true);
            visibility.state(43,false,new String[0],null);drain();drawn(false);
        } finally {clear();}
    }
    @Test public void revealingOldReturnDoesNotUnhideAnOverlappingSuccessor() throws Exception {
        bind();
        try {
            CountDownLatch one=new CountDownLatch(1),two=new CountDownLatch(1),revealed=new CountDownLatch(1);
            visibility.state(92,false,new String[]{"test.video"},ack(one));
            assertTrue(one.await(2,TimeUnit.SECONDS));
            visibility.state(93,false,new String[]{"test.video"},ack(two));
            assertTrue(two.await(2,TimeUnit.SECONDS));
            visibility.state(92,false,new String[0],ack(revealed));
            assertTrue(revealed.await(2,TimeUnit.SECONDS));drawn(true);
            visibility.state(93,false,new String[0],null);drain();drawn(false);
        } finally {clear();}
    }
    @Test public void rebindAndBridgeDeathCannotLeaveAnIconPermanentlyHidden() throws Exception {
        bind();
        try {
            CountDownLatch ready=new CountDownLatch(1);
            visibility.state(51,true,new String[]{"test.video"},ack(ready));
            assertTrue(ready.await(2,TimeUnit.SECONDS));drawn(true);
            main(()->{visibility.unbind(root);visibility.bind(root,changed);});
            drain();drawn(true);
            visibility.clear();drain();drawn(false);
        } finally {clear();}
    }
    @Test public void staleReadyCannotExposeAnIconAndHeartbeatKeepsItsAcknowledgement() throws Exception {
        bind();
        try {
            var stale=new java.util.concurrent.atomic.AtomicInteger();
            var ready=new CountDownLatch(1);
            // Queue all changes in one main turn, before any draw/commit can run.
            main(()->{
                visibility.state(70,false,new String[]{"test.video"},new IHomeIconsReady.Stub(){
                    @Override public void ready(long id){stale.incrementAndGet();}
                });
                visibility.state(70,false,new String[0],null);
                visibility.state(71,true,new String[]{"test.video"},ack(ready));
                visibility.state(71,true,new String[]{"test.video"},null);
            });
            assertTrue("Renewal discarded pending readiness",ready.await(2,TimeUnit.SECONDS));
            assertEquals("Released lease acknowledged a stale frame",0,stale.get());drawn(true);
            visibility.state(71,true,new String[0],null);drain();drawn(false);
        } finally {clear();}
    }
    @Test public void lostWindowCompletionExpiresWithoutChangingIconAlpha() throws Exception {
        bind();
        try {
            CountDownLatch ready=new CountDownLatch(1);
            visibility.state(61,false,new String[]{"test.video"},ack(ready));
            assertTrue(ready.await(2,TimeUnit.SECONDS));drawn(true);
            Thread.sleep(2100);drain();drawn(false);
        } finally {clear();}
    }
}
