# Verification — 2026-12-02

## Version 0.1.5-dev input relay (protocol 4, versionCode 7)

* Physical NE2213 testing exposed a confirmed failure in the old monitor architecture:
  InputDispatcher's stock `swipe-up` monitor cancelled the Ioncher monitor before
  MOVE/UP. Published sessions ended with input-cancel or watchdog. The separate
  SystemUI input monitor and autonomous HOME interception have been removed.
* The replacement hook uses Launcher3's existing input consumer/monitor, an input-only
  authenticated Binder session, admission before suppressing stock DOWN, ordered
  bounded input, consumer cleanup, Binder death and startup/active watchdogs. Scope
  now includes `com.android.launcher3` alongside SystemUI. Protocol 4 deliberately
  rejects installed experimental protocol 3; `interactive_recents_v4` defaults off.
* `./build.sh` passed on the final code: host native CTest, 14 bridge JVM tests
  (six gesture-policy and four input-order/bounds tests plus four existing tests),
  four surface-geometry JVM tests, nine installer/artifact-parser tests, both Xposed
  adapter builds, launcher/test APK, bridge AAR, lint and KernelSU packaging checks.
  Lint completed with warnings for private APIs in the hook and existing DexKit
  discovery usage; passing lint does not prove framework/OEM compatibility.
* All **17** launcher instrumentation tests passed on AOSP Android 14 x86_64.
  The added test verifies that an ordinary app cannot use the input-only endpoint.
* A platform-test-signed SystemUI instrumentation harness attached the actual Shell
  adapter and launcher service. A Launcher3 instrumentation donor used the actual
  configured Quickstep UID and MONITOR_INPUT permission. The original strict
  platform-certificate check rejected AOSP Launcher3 (signed with a separate system
  key); authentication now requires the configured package, exact UID, system-app
  flag and privileged input permission. Ordinary app callers remain rejected.
* The final protocol 4 harness run rejected a non-edge DOWN, then exercised live
  surface publication and scripted input for HOME, CANCEL returning to Settings,
  and pause -> overview -> relayed HOME-button DOWN/UP. All three completed through
  the client callback (`reason=client-finish`), without watchdog. The donor validated
  exact Quickstep input/cleanup methods and the stock recents input receiver method.
* The overview probe initially timed out: transient launch focus was missing, HOME's
  animation leash remained transparent and the stock `recents_animation_input_consumer`
  consumed touch. The adapter now shows the HOME target, requests overview focus via
  Shell and relays that existing consumer's input through the active session. After
  these changes the scripted overview HOME-button input completed successfully.
* These harnesses invoke admission/input directly and install a recording HookRuntime;
  they do **not** install real Xposed hooks. Synthetic IPC progress and overview
  button input are not evidence of actual pilfer arbitration, real finger input or
  LSPosed cleanup timing. Harness/test keys stay under ignored `out/`.
* The physical phone was disconnected during implementation of the new relay. Its
  last monitor-based experiment was disabled before disconnect. No new APK installation,
  Launcher3 LSPosed scope change or protocol 4 device gesture validation is claimed.
* Historical GitHub run 46880311980 (signer parser fix) succeeded; CI for this revision
  is tracked separately after pushing.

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
**not** been demonstrated. The old monitor-based attempt failed on the physical
phone; the replacement Quickstep relay is only exercised through scripted real-UID
IPC and Shell harnesses. Actual Xposed hook invocation, pilfer and input-receiver
routing, repeated interruption and consumer cleanup need physical device testing.
The recents prototype lacks full task history, dismissal and horizontal quick switch.
It currently retains live sessions for at most 15 seconds, then cancels back to the
app; leaving overview open indefinitely is not supported. Reversible custom app-open
animations, PiP/split/keyguard stress, rotation, client death during real ownership,
ARM frame-time measurements and modern libxposed loading remain outstanding. Do not
claim iOS-equivalent animations, universal gestures or Trebuchet parity from these checks.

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
