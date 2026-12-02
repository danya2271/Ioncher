# Device validation and recovery

The connected NE2213 running Android 14 / LineageOS 21 was used for launcher tests,
legacy LSPosed injection, authenticated Binder, Shell handler capture and input monitor
delivery. Earlier revisions were tested on Android 14/16 x86_64 emulators.
See [recorded verification](VERIFICATION.md). Scripted Shell animation cycles were
subsequently tested on Android 14. End-to-end physical gestures/Quickstep arbitration
and modern libxposed injection remain unverified.

1. Keep another working HOME launcher installed. Use a test device, not your only phone.
2. Install the debug launcher with `adb install -r launcher/build/outputs/apk/debug/launcher-debug.apk`.
3. Select Ioncher using Android's HOME role picker (also available in Ioncher settings).
4. Test launching, search, folders, dock persistence, widget consent/configuration,
   rotation, work-profile app badging, TalkBack and process recreation without root.
5. Install `dist/systemui-hook.apk` for LSPosed 1.9.2/legacy Xposed, or
   `dist/systemui-hook-modern.apk` for a modern **API 101+** runtime. Enable it in LSPosed,
   scope **only** `com.android.systemui`, then restart SystemUI/reboot manually.
6. Check `adb logcat -s IoncherHook IoncherBridge` and diagnostics in launcher settings.
   Observe normal transitions. System animations remain stock in the default mode.
7. Exercise home, recents, back, PiP, split screen, keyguard, rotation, app crash,
   launcher force-stop and SystemUI restart. These must retain stock behavior.
8. Measure frame times with Perfetto / FrameTimeline on 60/90/120 Hz devices.
   Compare baseline vs launcher; test sustained thermal load, not only a cold launch.

Recovery: disable the LSPosed module through the manager or the framework's documented
safe mode. If using the ZIP installer, disable/remove `ioncher` in KernelSU.
That ZIP does not enable/disable the LSPosed scope for you. Do not uninstall the only
HOME app; restore the old default HOME before removing Ioncher.

Before enabling the experimental HOME switch on a real device, run tests for merge/consume,
Binder death, stalled client, watchdog, exactly-once finish, unknown signatures and
unsupported transitions. Record ROM fingerprint, APK version/digest, refresh rate
and relevant LSPosed version; never include user data or surface handles.

The optional HOME experiment is under settings → «Анимация HOME».
It only attempts a narrow two-task fullscreen return to an icon on the visible page.
It does not supply interactive navigation gestures or custom recents. Its disposable
animation layer, watchdog, merge/consume hooks and Binder death cleanup require root
device testing before this setting can be recommended for everyday use.

«Системные жесты и Recents» is a separate opt-in prototype. Validate input capture,
finger-following frames, release-to-HOME, hold-to-overview, reverse/cancel,
task selection, Binder death and timeout with logs proving animation publication
and exactly-once completion. A stock swipe reaching HOME does not satisfy this test.
Version 0.1.4 should log `Adopted stock Shell recents request` before publication.
Verify that only one transition is started, that the original runner receives
cancellation, and that a declined/unknown request remains with stock Quickstep.
Restarting SystemUI on a secured phone can require unlocking again; do not mistake
the deliberately excluded keyguard path for a failed desktop gesture.

For a physical phone already using Ioncher, install the test APK and run
`adb -s SERIAL shell am instrument -w dev.ioncher.launcher.test/androidx.test.runner.AndroidJUnitRunner`.
This avoids Gradle's connected-test cleanup uninstalling the user's selected HOME.
