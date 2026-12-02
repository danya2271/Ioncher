# Verification — 2026-12-02

## Version 0.1.3-dev checks

* JDK 21, Gradle 9.3.1, AGP 9.1.1, compile/target SDK 37, min SDK 34.
  Launcher JNI built for arm64-v8a and x86_64. The custom GLES backdrop was removed;
  Android owns the selected static/live wallpaper.
* `./build.sh` passed: native CTest, four bridge JVM tests, five installer tests,
  all APK/AAR builds, lint for launcher/bridge/both hook flavors, and artifact checks.
  `apksigner`, 16 KB zip alignment, min-SDK metadata, isolated legacy/modern entry
  points, matching signer certificates, ZIP hashes and `SHA256SUMS` all passed.
* Twelve instrumentation tests passed on the connected NE2213, Android 14 / API 34,
  LineageOS 21, arm64, during the unlocked run before the final layout refactoring.
  Coverage includes normal HOME, actual app catalog/search, upward library drag,
  Binder identity rejection, platform adaptive-icon raster equivalence, system
  wallpaper flag, full-width grid, bidirectional page swipes, re-grab/reverse with
  no position jump, native spring completion and closing a spring inside a frame.
* Later physical-phone retries ran behind the secured keyguard after SystemUI was
  restarted. The layout test failed because new pages had no completed layout while
  the Activity was occluded. Those retries are recorded as failures, not passes.
  The pager was made persistent across catalog/row updates and the test now waits
  for completed layout. The complete set of twelve tests then passed on ordinary
  AOSP Android 14 x86_64 emulator startup, without the SystemUI instrumentation harness.
* APK updates were installed with `adb install -r` on the user's phone. Workspace
  and installed app data were preserved. UIAutomator on the unlocked phone reported
  the workspace at x=0..1080, y=125..1885 with no desktop Ioncher heading. An earlier
  revision had four passing instrumentation tests on Android 16 x86_64.
* Legacy LSPosed loading on the physical phone was verified through actual SystemUI
  logs: Shell recents handler captured, input monitor installed, authenticated Binder
  connected, interactive capability accepted. Input callback delivery was observed.
  Replacing an APK alone does not replace code already loaded in SystemUI.
* A separate, platform-test-signed emulator instrumentation harness was used for
  read-only contract discovery and adapter setup. Its files and public AOSP test
  signing material remain under ignored `out/`; none are included in the module.
  Initial harness runs omitted normal SystemUI services; those are not evidence of
  an animation or a working keyguard. The initialized-provider fallback and input
  monitor setup were verified after fixing the harness.

## Unverified and outstanding

A complete interactive drag -> live surface publication -> HOME/overview/cancel
cycle has **not** been demonstrated. The phone became secured again after SystemUI
restart; the hook intentionally excludes keyguard. A stock swipe reaching HOME is
not credited as our animation. The recents prototype lacks full recent-task history,
dismissal UI and validated Quickstep input arbitration. PiP/split/keyguard transition
stress, rotation, client death during real ownership, watchdog recovery, ARM frame-time
measurements and modern libxposed loading remain outstanding. Do not claim iOS-equivalent
system animations, universal gestures or Trebuchet parity from these checks.

Android 15/17 runtime tests and a fresh run on Android 16 remain outstanding. Work
profiles, widget provider configuration, TalkBack, very large font scales and real
60/90/120 Hz frame times need separate validation. A successful API 37 compilation
is not Android 17 runtime evidence. The known cold-launch input-timing issue also
needs further hardware investigation. Screenshots cannot be displayed in this tool
session; bounds/behavior were inspected with UIAutomator and tests, not pixel QA.

## Reproduce

```sh
./build.sh
ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests
```
