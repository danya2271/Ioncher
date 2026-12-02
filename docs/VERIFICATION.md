# Verification — 2026-12-02

## Version 0.1.4-dev motion revision

* `./build.sh` passed: host native CTest including monotonic critical-damping tests
  at 60/90/120 Hz, four launcher geometry JVM tests, four bridge JVM tests, nine
  installer/artifact-parser tests, APK/AAR builds, all lint and packaging checks.
  Geometry tests cover uniform scaling, portrait/landscape crops, continuity at
  release at 101 drag positions, cancellation and retargeting.
* Sixteen launcher instrumentation tests passed on AOSP Android 14 x86_64:
  the previous twelve plus 1:1 drawer travel/cancel, child-scroll non-interference,
  page dragging over clickable icons/slop and suppressing icon taps in mid-settle.
* A platform-test-signed harness exercised the actual Android 14 Shell controller:
  live target publication -> scripted progress -> HOME, cancellation returning to
  Settings, and overview -> HOME all completed via the client callback, before timeout.
  Updated client code with frame-coalesced progress was also exercised.
* Initial harness launches force-stopped SystemUI, breaking normal keyguard service
  connections. Those launches are not input-arbitration evidence. A subsequent
  `am instrument --no-restart` run kept the real SystemUI process and unlocked state.
  A Launcher3-context donor supplied a real PendingIntent: without a candidate the
  request remained unchanged; with a scripted candidate it was adapted, stock
  cancellation was delivered, Shell published one target and Ioncher completed HOME.
  The adapter was called directly and the original method invoked once by the harness,
  not intercepted through LSPosed. The donor needed root on the debuggable emulator
  because its test signer differed from Launcher3's. This is not device input QA.
* The user's physical phone was absent from ADB throughout this revision; no 0.1.4
  installation or performance assessment on that phone is claimed.
* GitHub runs 46867070502 and 46879430786 failed during signer-output parsing,
  after the Android builds passed. The second run captured the exact output:
  `V2 Signer: certificate SHA-256 digest: ...`. The verifier now accepts scheme,
  SDK-range and numbered labels, compares all signing digests and excludes Source
  Stamp certificates. A regression test covers the actual CI output. Remote CI is
  checked separately from the local build.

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

A real-finger drag -> live surface publication -> HOME/overview/cancel cycle has
**not** been demonstrated. Scripted Shell cycles above do not verify Quickstep input
arbitration, original-runner cleanup under real timing, or physical-device smoothness.
The phone became secured during earlier SystemUI restarts; the hook intentionally
excludes keyguard. A stock swipe reaching HOME is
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
