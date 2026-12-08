package dev.ioncher.hook;

import org.junit.Test;
import static org.junit.Assert.*;

public class LaunchIdentityTest {
    @Test public void launcherAliasMatchesTheLiveTaskActivityInTheSamePackage() {
        assertTrue(LaunchIdentity.matches(
            "org.telegram.messenger.web/org.telegram.messenger.DefaultIcon", "org.telegram.ui.LaunchActivity",
            java.util.List.of("org.telegram.messenger.web/org.telegram.ui.LaunchActivity")));
        assertTrue(LaunchIdentity.matches(
            "org.ungoogled.chromium.stable/com.google.android.apps.chrome.Main",
            "org.chromium.chrome.browser.ChromeTabbedActivity",
            java.util.List.of("org.ungoogled.chromium.stable/org.chromium.chrome.browser.ChromeTabbedActivity")));
        assertTrue(LaunchIdentity.matches("com.example/.LauncherAlias", ".Main",
            java.util.List.of("com.example/com.example.Main")));
        assertTrue(LaunchIdentity.matches("org.codeaurora.snapcam/com.android.camera.CameraLauncher",
            "com.google.android.apps.camera.legacy.app.activity.main.CameraActivity",
            java.util.List.of("org.codeaurora.snapcam/com.google.android.apps.camera.legacy.app.activity.main.CameraActivity")));
        assertTrue(LaunchIdentity.matches("com.android.dialer/com.android.dialer.main.impl.MainActivity",
            null, java.util.List.of("com.android.dialer/com.android.dialer.main.impl.MainActivity")));
    }
    @Test public void liveBaseMayKeepTheAliasOrAShortActivityName() {
        assertTrue(LaunchIdentity.matches("com.example/.LauncherAlias", ".Main",
            java.util.List.of("com.example/.LauncherAlias", "com.example/.Main")));
        assertTrue(LaunchIdentity.matches("com.example/.Main", null,
            java.util.List.of("com.example/.Main")));
    }
    @Test public void aliasesCannotClaimAnotherTaskInTheSamePackage() {
        assertFalse(LaunchIdentity.matches("com.example/.Main", null,
            java.util.List.of("com.example/com.example.SecondMain")));
        assertFalse(LaunchIdentity.matches("com.example/.Main", null,
            java.util.List.of("com.other/com.other.Main")));
        assertFalse(LaunchIdentity.matches("com.example/.Main", "com.example.Unrelated",
            java.util.List.of("com.example/com.example.Main")));
    }
    @Test public void malformedComponentsDoNotMatch() {
        assertFalse(LaunchIdentity.matches(null, null, java.util.List.of("com.example/com.example.Main")));
        assertFalse(LaunchIdentity.matches("com.example", null, java.util.List.of("com.example/.Main")));
        assertFalse(LaunchIdentity.matches("com.example/", null, java.util.List.of("com.example/.Main")));
        assertFalse(LaunchIdentity.matches("a".repeat(513), null, java.util.List.of("com.example/.Main")));
        assertFalse(LaunchIdentity.matches("com.example/.Main/Other", null,
            java.util.List.of("com.example/.Main")));
        assertFalse(LaunchIdentity.matches("com.example/.Main", null, null));
        assertFalse(LaunchIdentity.matches("com.example/.Main", null,
            java.util.Collections.nCopies(65, "com.example/.Main")));
    }
}
