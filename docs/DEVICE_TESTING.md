# Current revision: 0.1.16-dev / protocol 12

Update the complete KernelSU ZIP and reboot to load matching launcher, hook and system
provider payloads. Configured takeover requires SystemUI scope; the legacy relay without
a mounted system provider also needs Launcher3 scope. Select Ioncher as HOME and opt into
Собственный Quickstep. Health flags can be checked with
`dumpsys activity service dev.ioncher.quickstep/.ProviderControlService`.

The ZIP's `service.sh` installs the launcher and hook **after boot completes**. That first
SystemUI may have already injected the previous hook. Wait for `launcher: Success` and
`systemui-hook: Success` in the module install log, then reboot again unless the matching
APKs were installed before the first reboot. Verify LSPosed's loaded APK path against
`pm path dev.ioncher.hook`, not only `versionName`. PackageManager can also retain old
provider/overlay version metadata after RAM-mirror mount updates; compare file hashes
and use a same-signer `adb install -r` to refresh scan metadata if needed.

For 0.1.16, first open stock RecentsActivity, return to Ioncher and repeat takeover.
An unbound stock TouchInteractionService record with pid=0, not started and not restarting
must not permanently block takeover. A live/started/restarting stock service or competing
InputDispatcher channel must still prevent acquisition. Inspect timeout gate diagnostics
without recording channel tokens or surface handles.

Then lock for more than the five-second initialization deadline, unlock, and
verify provider `active=true` returns automatically with one input monitor. Repeat
short locks, long sleep, bridge process death and null/binding-death recovery. Transient
timeouts must log retry/stock restoration; unconfirmed disposal must remain blocked.
During app -> HOME, tap the same icon before settlement ends: expect
`Returning live task resumed without a second launch`, then `shell-reopen-commit` (or
its fallback). Swipe HOME again during reopen and verify continuity and one completion.
Repeat with an expired/rejected launch claim, another icon, canceled input and lockscreen.
Different-app recents launches still drain; record their gap rather than claim concurrency.
Use only apps launched from their matching HOME component; aliases/multiple live targets
may deliberately use ordinary launch. Verify no duplicate LauncherApps dispatch when
the claim races the launcher's 120 ms deadline.

Check app -> HOME -> same app, app -> HOME -> another app, opening -> immediate close,
close -> immediate reopen, repeated retargets, input cancellation, client death, lockscreen
and timeout. Verify only the latest transition controls depth/blur, endpoint commits occur
and no Ioncher wrappers remain. Window closure is capped at 260 ms; gesture HOME should settle in 140–260 ms based on remaining travel/speed.
Verify tapping empty space and a bottom HOME gesture exit both overview modes. Older
cards must be to the left; pulling right reveals them, and tapping their exposed edge
must select the correct task. During close-to-HOME, tap another icon before settlement
ends; ensure it launches, recents finishes once and no input consumer remains parked.
Catch the HOME return with a second swipe before it ends: the current pose must be
preserved, stale endpoint callbacks must not finish the new gesture, and the input panel
must accept input again. Block/load the launcher UI while swiping HOME: app surfaces must
continue on Shell. RECENTS/CANCEL must transfer their current pose exactly once before
launcher frames resume. Verify a fast gesture which finishes before UI initialization
does not show a stale overview later. Icons must remain near target size during crossfade.
Measure DOWN/admission -> first surface using `First recents surface frame: admissionMs=...`
plus Perfetto/FrameTimeline; the diagnostic excludes time before admission and is not
an end-to-end touch-latency measurement. Never log surface capabilities.
Measure frame pacing with blur enabled/disabled on physical hardware; fixed-radius blur
opacity is not by itself proof of lower GPU cost.
Test card snapping in both directions, touch takeover during entry/snap, cancellation,
multitouch and upward HOME-history dismissal. The live app-origin panel and HOME history
are still separate; full history and dismissal are not yet available in the live session.

Interrupt an icon launch at roughly 25/60/120/240 ms with a HOME swipe. Check that
the app never jumps to fullscreen before shrinking, follows the current finger from the
inherited pose, and finishes in the actual icon. Repeat with cancelled input, pause into
recents, layout refresh, rapid reopen and another app. Do not confuse the depth channel
with finger progress. Record final completion once, input restoration and absence of
Ioncher wrappers; also check wallpaper/blur/HOME continuity through the handoff. Reject
unexpected target/surface identity instead of applying saved geometry to another window.
Unknown `newTarget`/merge contracts must retain platform recovery and usable navigation.

Check preview detail at full card size, leftward overlap, memory after browsing many
tasks and a protected or absent snapshot. Only cached platform images are used; Binder
must transfer immutable shared memory without multi-megabyte inline pixel payloads.

The 0.1.16 revision passed Android 14 x86_64 instrumentation and three direct live
SystemUI provider lifecycle cycles. The phone disconnected before 0.1.16 installation.
The earlier 0.1.15 APKs and LSPosed injection path were verified on the Android 14 NE2213,
but that is not verification of the current fix or end-to-end gestures.
Earlier 0.1.14 physical HOME logs predate the final follow-up. Contract tests for 35–37
do not replace device runs. The earlier real WMShell harness was keyguard-gated and did
not validate merged animation ownership. Preserve these distinctions when recording results.

The earlier version-specific procedure below remains useful for legacy relay validation;
its scope, protocol and timing statements are historical.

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
