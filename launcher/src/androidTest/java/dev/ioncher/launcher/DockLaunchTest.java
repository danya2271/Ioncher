package dev.ioncher.launcher;

import android.content.ComponentName;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.os.UserHandle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.ILaunchClaim;
import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.launcher.bridge.BridgeState;
import dev.ioncher.launcher.model.AppEntry;
import dev.ioncher.launcher.model.WorkspaceStore;
import dev.ioncher.launcher.ui.WorkspacePager;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static dev.ioncher.launcher.WorkspaceDragTest.field;
import static dev.ioncher.launcher.WorkspaceDragTest.invoke;
import static dev.ioncher.launcher.WorkspaceDragTest.main;
import static org.junit.Assert.*;

/** Exercise real dock/workspace click listeners; a nonexistent fixture app never leaves HOME. */
@RunWith(AndroidJUnit4.class)
public class DockLaunchTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);
    private record Launch(String component, UserHandle user, Rect bounds) {}
    private void set(String name, Object value) throws Exception {
        Field f = HomeActivity.class.getDeclaredField(name);
        f.setAccessible(true); f.set(activity.getActivity(), value);
    }
    private void ready(boolean fixture) throws Exception {
        AtomicBoolean ready = new AtomicBoolean();
        long deadline = SystemClock.uptimeMillis() + 4000;
        do {
            main(() -> {
                var apps = (List<?>) field(activity.getActivity(), "apps");
                var dock = (LinearLayout) field(activity.getActivity(), "dock");
                ready.set(!apps.isEmpty() && dock.getChildCount() > 0 && !dock.isLayoutRequested() &&
                    dock.getChildAt(0).getHeight() > 0 &&
                    (!fixture || apps.get(0) instanceof AppEntry app &&
                        app.getComponent().getPackageName().equals("not.installed.ioncherfixture")));
            });
            if (ready.get()) return;
            SystemClock.sleep(32);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Dock/catalogue did not finish layout");
    }
    private Rect tap(boolean fromDock) {
        Rect expected = new Rect();
        main(() -> {
            HomeActivity home = activity.getActivity();
            var dock = (LinearLayout) field(home, "dock");
            var pager = (WorkspacePager) field(home, "pager");
            android.view.ViewGroup grid = null;
            for (int i = 0; i < pager.getChildCount(); i++)
                if (pager.getChildAt(i) instanceof dev.ioncher.launcher.ui.WorkspaceGrid candidate) {
                    pager.setPage(i, false); grid = candidate; break;
                }
            assertNotNull("No app workspace page", grid);
            var tile = (LinearLayout) (fromDock ? dock.getChildAt(0) : grid.getChildAt(0));
            View icon = tile.getChildAt(0);
            assertTrue(icon.getGlobalVisibleRect(expected));
            long time = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN,
                tile.getWidth() / 2f, tile.getHeight() / 2f, 0);
            MotionEvent up = MotionEvent.obtain(time, time + 1, MotionEvent.ACTION_UP,
                tile.getWidth() / 2f, tile.getHeight() / 2f, 0);
            try { assertTrue(tile.dispatchTouchEvent(down)); assertTrue(tile.dispatchTouchEvent(up)); }
            finally { down.recycle(); up.recycle(); }
            assertEquals(1f, icon.getScaleX(), 0f);
            assertEquals(1f, icon.getScaleY(), 0f);
        });
        return expected;
    }
    @Test public void dockAndWorkspaceUseTheClickedIconForTheSameBridgeAdmission() throws Exception {
        ready(false);
        ISystemUiSession previousBridge = BridgeState.INSTANCE.getSystemUi();
        AtomicReference<List<AppEntry>> previousApps = new AtomicReference<>();
        AtomicReference<WorkspaceStore> storeRef = new AtomicReference<>();
        var oldHome = new AtomicReference<List<String>>();
        var oldDock = new AtomicReference<List<String>>();
        var oldHidden = new AtomicReference<List<String>>();
        int[] oldPage = new int[1];
        var launches = new LinkedBlockingQueue<Launch>();
        var artwork=new java.util.concurrent.atomic.AtomicInteger(Color.TRANSPARENT);
        var app = new AppEntry("fixture", "Dock animation fixture",
            new ComponentName("not.installed.ioncherfixture", "not.installed.ioncherfixture.Main"),
            android.os.Process.myUserHandle(), new ColorDrawable(Color.BLUE), false);
        ISystemUiSession bridge = new ISystemUiSession.Stub() {
            @Override public void setObservationEnabled(boolean enabled) {}
            @Override public void setAnimationSettings(long revision, int openingZoom, int closingZoom, int blur, int speed) {}
            @Override public android.os.Bundle prepareShortcutLaunch(String pkg, String key, UserHandle user, Rect bounds, long time) { return null; }
            @Override public boolean prepareLaunch(String component, UserHandle user, Rect icon, long uptime) {
                assertEquals("Ticket arrived without the tile's activity image",Color.BLUE,artwork.get());
                launches.add(new Launch(component, user, new Rect(icon))); return true;
            }
            @Override public void cancelLaunch(long uptime) {}
            @Override public void setHomeIconArtwork(String component, android.graphics.Bitmap image) {
                assertEquals(app.getComponent().flattenToString(),component);
                assertFalse(image.isMutable());
                artwork.set(image.getPixel(96,96));
            }
            @Override public void setHomeTargets(String[] components, Rect[] icons) {}
            @Override public void setHomeTapTargets(String[] components, Rect[] tiles) {}
            @Override public void showOverview() {}
            @Override public boolean resumeReturningApp(String component, UserHandle user,
                                                       long uptime, ILaunchClaim claim) { return false; }
        };
        try {
            main(() -> {
                @SuppressWarnings("unchecked") List<AppEntry> apps = (List<AppEntry>) field(activity.getActivity(), "apps");
                previousApps.set(apps);
                WorkspaceStore store = (WorkspaceStore) field(activity.getActivity(), "store");
                storeRef.set(store);
                oldHome.set(new ArrayList<>(store.getHome())); oldDock.set(new ArrayList<>(store.getDock()));
                oldHidden.set(new ArrayList<>(store.getHidden())); oldPage[0] = store.getPage();
                set("apps", List.of(app));
                store.setHome(new ArrayList<>(List.of(app.getKey())));
                store.setDock(new ArrayList<>(List.of(app.getKey())));
                store.setHidden(new ArrayList<>());
                invoke(activity.getActivity(), "renderDesktop");
                BridgeState.INSTANCE.setSystemUi(bridge);
            });
            ready(true);
            Rect workspace = tap(false);
            Launch first = launches.poll(2, TimeUnit.SECONDS);
            assertNotNull("Workspace skipped SystemUI admission", first);
            assertEquals(workspace, first.bounds());
            SystemClock.sleep(32);
            Rect dock = tap(true);
            Launch second = launches.poll(2, TimeUnit.SECONDS);
            assertNotNull("Dock skipped SystemUI admission", second);
            assertEquals(dock, second.bounds());
            assertNotEquals(workspace, dock);
            assertEquals(app.getComponent().flattenToString(), first.component());
            assertEquals(first.component(), second.component());
            assertEquals(app.getUser(), second.user());
            // Production HOME registration hides both copies, including a desktop rebuild.
            var committed=new java.util.concurrent.CountDownLatch(1);
            dev.ioncher.launcher.motion.HomeIconVisibility.INSTANCE.state(88,false,
                new String[]{app.getComponent().getPackageName()},new dev.ioncher.bridge.IHomeIconsReady.Stub(){
                    @Override public void ready(long id){committed.countDown();}
                });
            assertTrue(committed.await(2,TimeUnit.SECONDS));
            main(()->{
                var icons=(java.util.Map<?,?>)field(activity.getActivity(),"iconViews");
                var copies=(List<?>)icons.get(app.getComponent().getPackageName());
                assertTrue(copies.size()>=2);
                for(Object copy:copies)assertTrue(((dev.ioncher.launcher.ui.AppIconView)copy).getTransitionHidden());
                invoke(activity.getActivity(),"renderDesktop");
                copies=(List<?>)icons.get(app.getComponent().getPackageName());
                for(Object copy:copies)assertTrue("Rebuild exposed leased icon",((dev.ioncher.launcher.ui.AppIconView)copy).getTransitionHidden());
            });
        } finally {
            dev.ioncher.launcher.motion.HomeIconVisibility.INSTANCE.state(88,false,new String[0],null);
            main(() -> {
                BridgeState.INSTANCE.setSystemUi(previousBridge);
                if (previousApps.get() != null) {
                    set("apps", previousApps.get());
                    WorkspaceStore store = storeRef.get();
                    store.setHome(new ArrayList<>(oldHome.get())); store.setDock(new ArrayList<>(oldDock.get()));
                    store.setHidden(new ArrayList<>(oldHidden.get())); store.setPage(oldPage[0]);
                    invoke(activity.getActivity(), "renderDesktop");
                }
            });
        }
    }
}
