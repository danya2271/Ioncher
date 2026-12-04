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
   scope `com.android.systemui` **and** `com.android.launcher3`, then reboot to load
   both hooks. Verify the actual recents provider is the system Launcher3 package.
6. Check `adb logcat -s IoncherHook IoncherBridge` and diagnostics in launcher settings.
   Observe normal transitions. Supported icon launch/return transitions should report window ownership and FINISHED;
   unknown cases must retain stock handling.
7. Exercise home, recents, back, PiP, split screen, keyguard, rotation, app crash,
   launcher force-stop and SystemUI restart. These must retain stock behavior.
8. Measure frame times with Perfetto / FrameTimeline on 60/90/120 Hz devices.
   Compare baseline vs launcher; test sustained thermal load, not only a cold launch.

Recovery: disable the LSPosed module through the manager or the framework's documented
safe mode. If using the ZIP installer, disable/remove `ioncher` in KernelSU.
That ZIP does not enable/disable the LSPosed scope for you. Do not uninstall the only
HOME app; restore the old default HOME before removing Ioncher.

«Системные жесты и недавние» controls protocol 6 (the existing setting is retained).
Old experimental settings are ignored. Update both companion APKs and reboot; ordinary
HOME must still work if either bridge or scope is missing.
Validate finger-following frames, release-to-HOME, hold-to-overview, reverse/cancel,
task selection, consumer replacement, Binder death and timeout with logs proving
publication and exactly-once completion. A stock swipe reaching HOME is not evidence.
Version 0.1.8 must report `Window endpoint committed` / `Recents endpoint committed`
with `fallback=false` before finishing. Exercise the final icon frame, launch/return,
overview -> HOME, overview -> selected task, cancellation and rapid retargeting.
Confirm SurfaceFlinger has no Ioncher transition icon/HOME/recents wrappers afterward.
Version 0.1.6 should log `Vertical Quickstep stream admitted after direction lock`, then
`Interactive recents published` and `Quickstep release`; completion should report
`reason=client-finish`, not watchdog. Check InputDispatcher shows only the stock
swipe-up monitor taking input; there must be no `Ioncher gestures` monitor.
Test gestures disabled, missing client, missing Launcher3 scope and unknown contracts:
stock navigation must still work. Test horizontal quick switch in both directions;
it must stay with the stock deferred-start consumer, with no Ioncher admission. Record ROM/APK/runtime versions
and frame times without recording surface handles or user data.

Restarting SystemUI on a secured phone can require unlocking again; do not mistake
the deliberately excluded keyguard path for a failed desktop gesture.

For a physical phone already using Ioncher, install the test APK and run
`adb -s SERIAL shell am instrument -w dev.ioncher.launcher.test/androidx.test.runner.AndroidJUnitRunner`.
This avoids Gradle's connected-test cleanup uninstalling the user's selected HOME.

`./build.sh --device-tests` now installs both target/test APKs with `adb install -r`
and runs instrumentation directly, preserving HOME and workspace. It checks the actual
JUnit/instrumentation result rather than trusting adb exit status. Logs are saved to
`out/device-tests/`. Hook tests use recording callbacks/Quickstep fixtures and do not
prove LSPosed injection. Physical-device use still updates the installed legacy hook APK;
reboot afterward to reload the selected companion version.
