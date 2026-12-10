package dev.ioncher.launcher;

import android.app.AlertDialog;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;
import dev.ioncher.bridge.AnimationSettings;
import dev.ioncher.bridge.ISystemUiSession;
import dev.ioncher.launcher.bridge.BridgeState;
import dev.ioncher.launcher.motion.AnimationPreferences;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static dev.ioncher.launcher.WorkspaceDragTest.main;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AnimationSettingsDialogTest {
    @Rule public ActivityTestRule<HomeActivity> activity = new ActivityTestRule<>(HomeActivity.class);

    @Test public void aSliderUpdatesTheBridgeAndPreferencesBeforeClosingSettings() throws Exception {
        var oldBridge = BridgeState.INSTANCE.getSystemUi();
        var oldSettings = AnimationPreferences.INSTANCE.getCurrent();
        var updates = new LinkedBlockingQueue<AnimationSettings>();
        var dialog = new AtomicReference<AlertDialog>();
        BridgeState.INSTANCE.setSystemUi(new ISystemUiSession.Default() {
            private final IBinder binder = new Binder();
            @Override public IBinder asBinder() { return binder; }
            @Override public void setAnimationSettings(long revision, int openingZoom, int closingZoom, int blur, int speed) {
                updates.add(new AnimationSettings(openingZoom, closingZoom, blur, speed));
            }
        });
        int zoom = oldSettings.openingZoom() == 17 ? 18 : 17;
        try {
            main(() -> {
                var method = HomeActivity.class.getDeclaredMethod("animationSettings");
                method.setAccessible(true);
                dialog.set((AlertDialog) method.invoke(activity.getActivity()));
                SeekBar slider = findSlider(dialog.get().getWindow().getDecorView(), "Зум обоев при открытии");
                assertNotNull(slider);
                Bundle args = new Bundle();
                args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, zoom);
                assertTrue(slider.performAccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), args));
                assertTrue(dialog.get().isShowing());
                assertEquals(zoom, AnimationPreferences.INSTANCE.getCurrent().openingZoom());
                assertEquals(zoom, activity.getActivity().getSharedPreferences("animations", 0).getInt("opening_zoom", -1));
            });
            assertNotNull("Slider did not send a live update", waitFor(updates, settings -> settings.openingZoom() == zoom));
            main(() -> {
                assertTrue(dialog.get().isShowing());
                dialog.get().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                assertTrue(dialog.get().isShowing());
            });
            assertEquals(AnimationSettings.DEFAULT, waitFor(updates, AnimationSettings.DEFAULT::equals));
        } finally {
            BridgeState.INSTANCE.setSystemUi(oldBridge);
            main(() -> {
                if (dialog.get() != null) dialog.get().dismiss();
                AnimationPreferences.INSTANCE.update(oldSettings);
            });
        }
    }

    private static AnimationSettings waitFor(LinkedBlockingQueue<AnimationSettings> updates,
                                              Predicate<AnimationSettings> matches) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            var value = updates.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            if (value == null || matches.test(value)) return value;
        }
        return null;
    }
    private static SeekBar findSlider(View view, String name) {
        if (view instanceof SeekBar bar && name.contentEquals(bar.getContentDescription())) return bar;
        if (view instanceof ViewGroup group) for (int i=0; i<group.getChildCount(); i++) {
            var found = findSlider(group.getChildAt(i), name);
            if (found != null) return found;
        }
        return null;
    }
}
