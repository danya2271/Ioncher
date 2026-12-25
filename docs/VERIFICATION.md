# Verification — 2026-12-25

## 0.1.41-dev / protocol 24 / versionCode 43

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/stability/full-build.log`.

* Native CTest **6/6**; JVM: launcher **37**, bridge **54**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **75/75**, hook **128/128**,
  provider **2/2** (**205 total**). Coverage includes deferred completion on an
  inline executor, cancellation after the callback returns, abandoned input,
  focused tasks at the query cap and profile-scoped pin repair.
* On 0.1.40 the live Shell fixture launched Settings while a Clock gesture was
  still active. The controller finished inside the task-appearance callback;
  Shell tried to reuse an already released transition root and admission stayed
  blocked. On 0.1.41 both direct launch during a drag and tapping the expanded
  Quick Settings gear over an artificially interrupted session ended with
  `external-launch`. Each subsequent HOME swipe reached `shell-home-commit`.
  SystemUI kept the same PID across the scenarios, temporary layers cleared and
  stock input was restored. Logs: ignored `out/stability/before-runtime.log` and
  `out/stability/final-shade-runtime.log`. This did not reproduce a phone reboot
  or establish the cause of the reported physical SystemUI restart.
* A test publisher pinned `proxgram.chats`. Reinstating only the pre-pin grid
  left Android's pin intact but invisible on 0.1.40. With the new launcher the
  missing tile appeared at index 12, launched the chat activity, survived a
  restart without duplication and stayed gone after explicit removal. Logs:
  ignored `out/stability/orphan.log` and `out/stability/pin-test.log`.
* Installer checks **11/11**, Android lint, both hook variants, signing,
  alignment, KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.41-dev-kernelsu.zip` (**5,120,361 bytes**), SHA-256
  `0ea4ac364b01568448106e6a0cd1ba153076fd82e81fcef121f8869914452e23`.

## 0.1.40-dev / protocol 24 / versionCode 42

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/icon-drag/full-build.log`.

* Native CTest **6/6**; JVM: launcher **37**, bridge **54**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **74/74**, hook **125/125**,
  provider **2/2** (**201 total**). Checks include holding versus moving, small
  touch jitter, swap and edge paging, cancellation and persistence, moving a
  folder member, and rejecting stale or wrong-profile launch cookies.
* The test publisher's system request was dropped in cell 14, moved to 13, and
  opened its chat activity. A second dynamic shortcut was dragged directly from
  the popup into cell 14 beside the first and the main app. Cancellation by
  button or out-of-grid drop, automatic placement and cleanup were exercised.
  Logs: ignored `out/icon-drag/{place,dynamic,retry-cancel}.log`.
* The live InputDispatcher/WMShell fixture launched both actions on the same
  task. Their first app bounds matched their separate 152 px icons centered
  at x=415 and x=664. Both returns targeted the corresponding tile, reached
  `shell-home-commit`, cleared temporary layers and restored stock input.
  See ignored `out/icon-drag/two-shortcuts.log`. This was not a physical
  LSPosed or ProxGram test.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.40-dev-kernelsu.zip` (**5,120,311 bytes**), SHA-256
  `d258a2307d0dfe8761321b9b81aeabfd139a8a3d51acd4d47cea6edeaeed9492`.

## 0.1.39-dev / protocol 23 / versionCode 41

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/exit-pin/full-build.log`.

* Native CTest **6/6**; JVM: launcher **36**, bridge **53**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **72/72**, hook **123/123**,
  provider **2/2** (**197 total**). Coverage includes stale exit acknowledgements,
  final-transaction recovery, shortcut identity and profile-specific placement.
* A test publisher reported `isRequestPinShortcutSupported()` changing from
  false to true. Cancellation left the workspace unchanged. Accepting twice kept
  one tile; after restarting HOME, tapping it opened the test chat activity, not
  the main screen. Adding and removing a second dynamic shortcut through the
  menu preserved the first action. Removing the fixtures restored the original
  layout. Logs: ignored `out/exit-pin/check.log`, `remove.log` and `menu.log`.
* The live InputDispatcher/WMShell fixture opened Settings from its card and
  returned to HOME from both app-origin and HOME-origin overview. The first
  HOME run cancelled during entry, before the exit under test; the two reruns
  reached overview and exited to HOME. Each successful run cleared the session
  and restored stock input. Logs: ignored `out/exit-pin/after-app.log` and
  `out/exit-pin/final-*-to-home.log`. Screen recordings are not proof of
  physical frame pacing or the absence of a single-frame artifact on a phone.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.39-dev-kernelsu.zip` (**5,088,285 bytes**), SHA-256
  `7cba443967deb3284825244313af5b0d7c4d1815c17a517fec41228b9e3ded1a`.

## 0.1.38-dev / protocol 23 / versionCode 40

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/card-open/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **53**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **69/69**, hook **122/122**,
  provider **2/2** (**193 total**). Tests check opaque card-to-fullscreen spring
  motion, shrinking corners, exact terminal pose, compositor acknowledgement,
  one-use task/user/package matching, expiry and stale-session cancellation.
  Launcher selection keeps the panel until completion and passes its actual bounds.
* The initialized WMShell/InputDispatcher fixture selected Settings and Clock
  from central and exposed side cards, both after app-origin overview and from
  ordinary HOME history. A central card `(172,268)-(906,1573)` and side card
  `(-132,306)-(562,1539)` matched the first live task pose and corner radius.
  A later sample expanded toward fullscreen; the selected task acquired focus,
  the overview closed, temporary layers cleared, and stock input was restored.
  Logs: ignored `out/card-open/final-{app-center-1200,app-side-1200,home-side-1200}-*.log`
  and `out/card-open/home-center-1200-*.log`.
* A side-card tap 185 ms after gesture release, while the live recents session
  was still active, waited for adoption and opened Clock from the correct pose.
  A repeat interrupted by an emulator disconnect passed after reconnection;
  see ignored `out/card-open/verified-early-side-run.log`.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.38-dev-kernelsu.zip` (**5,078,077 bytes**), SHA-256
  `53c13279b28eb6d963a4993e1610246a9a4fe930509681c58a5169273b07a1ab`.

Physical LSPosed pacing, snapshot-to-live pixel continuity, cold task restoration,
Android 15–17 and OEM layouts remain unverified.

## 0.1.37-dev / protocol 22 / versionCode 39

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/pip-home/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **51**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **69/69**, hook **118/118**,
  provider **2/2** (**189 total**). Tests cover saved/non-auto-enter parameters,
  auto-entry allowed and denied by the collected target, missing metadata, and
  normal HOME settling without suppressing the user-leave hint.
* The live InputDispatcher/WMShell fixture reproduced the skipped close with
  saved PiP parameters on 0.1.36 (`platform-pip-home`, no PiP). With the fix the
  same gesture reached `shell-home-commit` (release to commit 278 ms), without
  entering PiP. Legacy PiP also reached that endpoint, then entered PiP on
  user-leave. Auto-PiP still entered through Shell; overview and cancel did not
  pin the task. Temporary layers cleared and stock input was restored.
  Logs: ignored `out/pip-home/{baseline-saved-home,saved-home,legacy-home,auto-home,auto-overview,auto-cancel}.log`.
* YouTube itself, physical LSPosed, Android 15–17 and OEM devices were not tested.
  This does not verify a seamless final system PiP animation.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.37-dev-kernelsu.zip` (**5,068,765 bytes**), SHA-256
  `80f00278bb17b69edf5d38ff83da67ebbf41824c953f4f69d6cc5f05fa2b5c93`.

## 0.1.36-dev / protocol 22 / versionCode 38

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/pip-drag/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **51**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **69/69**, hook **117/117**,
  provider **2/2** (**188 total**). New lifecycle tests cover PiP startup during
  drag, early HOME release under the startup watchdog, exactly-once HOME finish
  with user-leave, overview/cancel without user-leave, and Shell cancellation.
* The live InputDispatcher/WMShell fixture exercised automatic and legacy PiP
  HOME, overview and cancellation, plus HOME with saved non-auto-enter params.
  Before UP the fullscreen task was published and its width shrank from 1080px
  to approximately 707–722px. HOME entered PiP for automatic and legacy players;
  overview and cancellation did not. Sessions cleared temporary layers and
  stock input restoration was acknowledged. Logs: ignored
  `out/pip-drag/final-*.log` and `out/pip-drag/hidden-*-home.log`.
* Recordings still show a short fullscreen reappearance during Android's final
  PiP animation. Hiding the disposable Shell leash did not remove it. This is
  not a claim of seamless PiP settlement, physical LSPosed frame pacing or
  Android 15–17/OEM compatibility. No private PiP controller was replaced.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.36-dev-kernelsu.zip` (**5,068,680 bytes**), SHA-256
  `8c0e2fe832b3da33067268aadaf3845e74853d0f61e0dea778eb34de5b82d814`.

## 0.1.35-dev / protocol 22 / versionCode 37

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/overview-wallpaper/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **51**, hook **33 legacy + 33 modern**.
* Android 14 x86_64 instrumentation: launcher **69/69**, hook **114/114**,
  provider **2/2** (**185 total**). Tests verify that the wallpaper moves while
  the live task settles, reaches the resting scale before a delayed preview
  draws, and stays at rest through the preview blend. The hook rejects invalid
  travel and blend combinations.
* A live Settings-to-overview run used InputDispatcher and the initialized WMShell.
  It completed with `overview-settled`, cleared temporary layers, and restored
  stock input. Recording and logs: ignored `out/overview-entry/synced.mp4` and
  `out/overview-entry/synced-runtime.log`. No physical LSPosed or OEM test.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.35-dev-kernelsu.zip` (**5,069,216 bytes**), SHA-256
  `a9d7f97c1357dff77e2f6a8d3f7eacfb9d5d6ed579b3ad2bb8b71155d9ab71af`.

## 0.1.34-dev / protocol 21 / versionCode 36

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/overview-entry/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **51**, hook **32 legacy + 32 modern**.
* Android 14 x86_64 instrumentation: launcher **69/69**, hook **113/113**,
  provider **2/2** (**184 total**). Coverage includes the exact live-to-card pose,
  handoff only after a replacement frame is drawn, recovery when a draw or commit
  acknowledgement is missing, and reuse of the prepared window without taking
  input during the return to HOME.
* The live emulator fixture swiped from Settings into Ioncher overview through
  InputDispatcher and the initialized WMShell. The session ended once with
  `overview-settled`, temporary recents/blur layers were gone, and stock input
  was restored. Recording and runtime output: ignored
  `out/overview-entry/final.mp4` and `out/overview-entry/final-runtime.log`.
  The fixture does not load LSPosed or verify physical frame pacing.
* Installer checks **11/11**, both hook flavors, Android lint, signing, alignment,
  KernelSU payloads and checksums passed.
* ZIP: `dist/Ioncher-0.1.34-dev-kernelsu.zip` (**5,073,062 bytes**), SHA-256
  `28785271107654b877d6f7e771e74f5fda2a5eebdc022c5b607d80d6c1c0efa3`.

## 0.1.33-dev / protocol 20 / versionCode 35

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/return-tap/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **51**,
  hook **32 legacy + 32 modern**. Tests cover braking from the sampled pose and
  velocities, exact rest, safe bounds and continuity of the resumed trajectory.
* Android 14 / API 34 x86_64 instrumentation: launcher **67/67**, hook **113/113**,
  provider **2/2** (**182 total**). Tests check stock monitor pass-through,
  duplicate and stale tap delivery, caller validation, and exact-once completion
  when the old HOME acknowledgement arrives after a tap.
* A platform-test-signed emulator fixture reused the initialized SystemUI and
  WMShell, waited for stock input disposal and exercised the production provider
  through InputDispatcher. Scripted touchscreen gestures/taps reproduced the
  lost icon clicks on 0.1.32. On 0.1.33 the tap began and ended before session
  cleanup in four cases: early and late Settings reopen, Settings to Clock,
  and cancelled tap. Settings resumed without a new launcher start, Clock joined
  the live transition, and cancellation completed HOME. Final focus was correct,
  no app motion or icon artwork layers remained, and stock input was restored.
  Logs: ignored `out/return-tap/{baseline-fast,final}-runtime.log`.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.33-dev-kernelsu.zip` (**5,061,810 bytes**), SHA-256
  `f70bf3b792519cfb8a376c00c87e702a2eafdb5e6259582aae4db7af17820247`.

The live fixture did not install LSPosed hooks. Physical gesture pacing and
Android 15–17/OEM input and compositor behavior remain unverified.

## 0.1.32-dev / protocol 19 / versionCode 34

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/unified-recents/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **49**,
  hook **32 legacy + 32 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **67/67**, hook **110/110**,
  provider **2/2** (**179 total**).
* Tests cover HOME overview geometry at intermediate progress, dismissal after
  adoption from a live task, continuity on the first reflow frame, and the same
  panel surviving the old live session's end. Shell-clock tests verify same- and
  different-app launches while the last HOME frame waits for acknowledgement;
  a stale acknowledgement cannot complete the new animation.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.32-dev-kernelsu.zip` (**5,048,610 bytes**), SHA-256
  `dde72cbedcb7302fb328a438693e48ed4485b33a73b72fe18e17b82d3a89ceef`.

No physical LSPosed injection, compositor motion measurements or Android 15–17/OEM
runtime verification was performed in this run.

## 0.1.31-dev / protocol 18 / versionCode 33

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/ease-out/full-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **49**,
  hook **32 legacy + 32 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **64/64**, hook **108/108**,
  provider **2/2** (**174 total**).
* Tests sample the restored spring and quadratic window curves, zoom/blur ease-out
  through the full interval, proportional timing with a custom profile, and the
  existing early-HOME blending and exactly-once finish contracts.
* The settings dialog test sends a slider update and reset before dismissal and
  checks the locally saved setting. The hook test verifies immediate in-memory
  update, caller identity, stale-revision rejection, and invalid input bounds.
  These are emulator contract tests, not physical compositor measurements.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.31-dev-kernelsu.zip` (**5,032,035 bytes**), SHA-256
  `f5567eee3a74961af15ec84131770b249e1a69f40be3b30eb2ac1a02576909b8`.

## 0.1.30-dev / protocol 17 / versionCode 32

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/cubic-window/final-overlap-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **47**,
  hook **32 legacy + 32 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **63/63**, hook **107/107**,
  provider **2/2** (**172 total**).
* Tests verify cubic window geometry, bounded incoming momentum, and continuity of
  position and velocity when joining different curves. The Shell-clock test releases
  HOME before the incoming targets are rendered, checks the inherited pose and scale,
  then observes braking, exact return, and a single completion after acknowledgement.
* Android fixtures reject an unrelated pending transition, a different task or HOME
  layer, rotation, PiP and keyguard. Overview takeover and icon-lifetime regressions
  pass. Tests do not inject LSPosed or establish device frame pacing.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed. The packaging verifier checks
  both cubic and overlap JNI symbols on ARM64 and x86_64.
* ZIP: `dist/Ioncher-0.1.30-dev-kernelsu.zip` (**5,027,153 bytes**), SHA-256
  `8e3a8a18f46f2e5e50b11816414cb4c2b1fe688c8df783f2aff10382ccfdf6f6`.

## 0.1.29-dev / protocol 17 / versionCode 31

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/wallpaper-40/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **43**, hook **32 legacy + 32 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **63/63**, hook **102/102**,
  provider **2/2** (**167 total**).
* Tests cover the 1.40× centered scale with parallax, full-duration range on a capped
  platform, and a single worker-created layer reused until it is invalidated.
* An isolated Android 14 fixture sampled displayed pixels at 1×, 1.20× and 1.40×.
  The static wallpaper returned to identical interior pixels at 1×; a live test
  wallpaper changed color and content through the same mirror at 1.40×. The test
  wallpaper and its temporary fixture were removed afterward. Results do not
  establish SystemUI injection, physical frame pacing or compatibility with OEMs.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.29-dev-kernelsu.zip` (**5,002,624 bytes**), SHA-256
  `9d093aaa5bba4ff92cc9901f3277e038ea0a1f7c5ac1a230fa5d6a9e01c8fc1b`.

## 0.1.28-dev / protocol 17 / versionCode 30

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/backdrop-clock/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **43**, hook **30 legacy + 30 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **63/63**, hook **101/101**,
  provider **2/2** (**166 total**).
* Host and JVM tests cover the symmetric, full-duration backdrop curve at 60/90/120Hz,
  exact endpoints, partial return/reopen, fast HOME settlements, and the conversion
  from the wrapper's +4.25% inset to Android's inverted zoom-out request.
* The Android numeric handoff exercises the production window and gesture paths with
  JNI loaded. Existing window/recents endpoint, PiP policy and icon-lease tests passed.
* Installer checks **11/11**, both hook flavors, Android lint, matching APK signers,
  zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.28-dev-kernelsu.zip` (**4,998,203 bytes**), SHA-256
  `837f922dd414edbcf4ef628fde5f7c08cbe6a84b35e98339b49553002c635b98`.

No LSPosed injection or physical/OEM visual verification was performed. Wallpaper
zoom and blur composition may differ by device, as recorded in COMPATIBILITY.

## 0.1.27-dev / protocol 17 / versionCode 29

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/blur-fade/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **41**, hook **28 legacy + 28 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **63/63**, hook **101/101**,
  provider **2/2** (**166 total**).
* Host tests sample the applied blur-region opacity along quadratic closes at
  **60/90/120Hz**, **140/260ms**, multiple incoming speeds and short remaining size gaps.
  They verify monotonic clearing, distributed per-frame changes, a broad midpoint fade,
  exact-zero endpoints and the ordinary quadratic close's single temporal smoothstep.
* JVM tests use production WindowTrajectory and RecentsMotionState settlement rather
  than only synthetic size samples. Existing release/re-catch/reversal, handoff, layer,
  input and icon-lifetime regressions pass; opening blur and timings are unchanged.
* Both APK processes require JNI and compare the updated native envelope with the Java
  reference. New JNI tests sample composed opacity across refresh rates and size gaps.
  Validation covers bounded HOME size anchors and rejects malformed state without writes.
* Installer checks **11/11**, both LSPosed APK builds, Android lint, ARM64/x86_64 native
  libraries, matching APK signers, zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.27-dev-kernelsu.zip` (**4,993,980 bytes**), SHA-256
  `3e1c30cea06d8d22678ac3b1b9d250450bb6ad33942ff505da7c9d38b13f7019`.

Only the AOSP Android 14 emulator without LSPosed injection was connected. Mathematical
frame samples verify the envelope, not physical display pacing or OEM blur composition.
Physical smoothness, Android 15–17 and OEM behavior remain unverified, as recorded in
COMPATIBILITY. Protocol 17 is unchanged; companion payloads should be updated together.
Generated artifacts, local SDK settings and signing material are not committed.

## 0.1.26-dev / protocol 17 / versionCode 28

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/gesture-blur/final-build.log`.

* Native CTest **6/6**; JVM: launcher **34**, bridge **40**, hook **27 legacy + 27 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **62/62**, hook **100/100**,
  provider **2/2** (**164 total**).
* The new host C++ appearance suite verifies monotonic size-driven alpha, bounded
  corners, exact endpoints, reversal, early blur, near-icon blur fade, overview layer
  selection, re-catch/reopening continuity and rejected-input non-mutation.
* Both APK processes explicitly require JNI and compare icon morph and stateful blur
  samples against the Java reference. Missing symbols/fallback cannot satisfy these
  tests. Window-to-gesture blur transfer copies independent numeric state and clears
  stale state; it does not add surface capability publication.
* Android Shell-clock tests verify first input, release and re-catch publish inline,
  ongoing MOVE coalesces to vsync, and closed motion stops writing. Dispatch tests
  verify exact executor/Looper identity, unknown/replaced executors, foreign callers,
  and callback exceptions without retry. Existing icon handoff, fullscreen PiP,
  joined-motion, caller authentication and input recovery regressions passed.
* Installer checks **11/11**, both LSPosed APK builds, Android lint, ARM64/x86_64 native
  libraries, matching APK signers, zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.26-dev-kernelsu.zip` (**5,003,200 bytes**), SHA-256
  `7ca0146b58f7ebf54d5cc49bd18e954aed4defe08787cf79e992469694aff5ca`.

The AOSP Android 14 emulator was the only connected device, without LSPosed injection.
Tests verify production numeric/IPC/clock contracts, not physical blur composition,
end-to-end gesture latency or compositor pacing. Actual WMShell target acquisition and
HOME's icon-free/revealed-frame acknowledgement still remain asynchronous. Physical
LSPosed, Android 15–17 and OEM behavior remain unverified as described in COMPATIBILITY.
Protocol 17 is unchanged; update companion payloads together. Generated artifacts and
local SDK/signing material are not committed.

## 0.1.25-dev / protocol 17 / versionCode 27

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/icon-morph/final-build.log`.

* Native CTest **5/5**; JVM: launcher **34**, bridge **38**, hook **21 legacy + 21 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **59/59**, hook **92/92**,
  provider **2/2** (**153 total**).
* New JVM tests cover size-driven alpha, early card corners, bounded radius, exact
  endpoints, current-pose reversal and unchanged 260/380ms timing. Existing geometry,
  motion, input and endpoint handoff tests passed.
* New Android tests compare shared painter pixels/adaptive masks and activity artwork,
  resource-density-preserving rasterization, immutable bounded copied icon buffers,
  and exact dock/workspace image publication before the launch ticket.
* Installer checks **11/11**, both LSPosed APK builds, Android lint, ARM64/x86_64 native
  libraries, matching APK signers, zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.25-dev-kernelsu.zip` (**4,978,210 bytes**), SHA-256
  `915e3f1bd04e18fde3bf9046d81bee0f80346c95399838c606370ccf6bf87e26`.

Only the AOSP Android 14 emulator was connected, without LSPosed injection. Tests verify
production numeric/painter/IPC contracts, not physical visual quality or OEM compositor
frame pacing. The final window corner fraction approximates the silhouette; exact
adaptive shape is in the icon pixels. Physical device, Android 15–17 and OEM appearance
remain unverified. Protocol 16 is refused; update all companion payloads together.

## 0.1.24-dev / protocol 16 / versionCode 26

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/icon-handoff/verified-build.log`.

* Native CTest **5/5**; JVM: launcher **34**, bridge **34**, hook **21 legacy + 21 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **57/57**, hook **91/91**,
  provider **2/2** (**150 total**).
* New regressions verify icon-bearing HOME frame acknowledgement, retained artwork until
  that acknowledgement, wrong-ID/duplicate/late replies, bounded handoff timeout and
  cancellation, overlap-safe reveal, and live recents controller completion only after
  reveal readiness. Existing fullscreen PiP, dock, motion and lifecycle tests passed.
* Installer checks **11/11**, both LSPosed APK builds, Android lint, ARM64/x86_64 native
  libraries, matching APK signers, zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.24-dev-kernelsu.zip` (**4,966,067 bytes**), SHA-256
  `92956a349480f1880ec988619c91ca3d83a9718559b0a68ba75a0a5c933cc1fa`.

The connected device is an AOSP Android 14 emulator without LSPosed injection. Tests
exercise production state/IPC ordering and real launcher Views/frame commits, not a
physical display-present fence or actual injected OEM animations. Physical verification
of the reported blink fix and Android 15–17/OEM buffer ordering remain outstanding.
Protocol 15 is refused; update all companion payloads together.

## 0.1.23-dev / protocol 15 / versionCode 25

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/close-pip/verified-build.log`.

* Native CTest **5/5**; JVM: launcher **34**, bridge **34**, hook **21 legacy + 21 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **55/55**, hook **88/88**,
  provider **2/2** (**145 total**).
* New regressions cover collected fullscreen CLOSE/TO_BACK with saved manual/auto-PiP
  arguments; pinned/CHANGE and non-independent pinned child refusal before surface
  acquisition; icon-free frame readiness; unchanged icon pixels/bounds; overlapping
  window/recents IDs; stale replies; renewal; cleanup/expiry; desktop rebuild and real
  dock/workspace icon registration; OPEN without a running HOME renderer; missing
  closing-frame readiness recovery. Existing motion, input and lifecycle tests passed.
* Installer checks **11/11**, both LSPosed APK builds, Android lint, ARM64/x86_64 native
  libraries, matching APK signers, zip alignment, KernelSU payload and checksums passed.
* ZIP: `dist/Ioncher-0.1.23-dev-kernelsu.zip` (**4,962,832 bytes**), SHA-256
  `64b5cfd8885003aff374388aac413a309fa3a307c588f83cf23eb2f07be62c8a`.

Only the AOSP Android 14 emulator was connected, without LSPosed injection. Tests use
production logic with synthetic Shell metadata and real launcher Views/commit callbacks;
they do not establish physical PiP gesture handoff, pixel-perfect compositor ordering,
frame pacing, or Android 15–17/OEM compatibility. Those remain unverified as recorded in
`COMPATIBILITY.md`. Generated APKs, local SDK settings and signing material are not committed.

## 0.1.22-dev / protocol 14 / versionCode 24

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored `out/home-latency/final-build-0.1.22-r3.log`.

* Native CTest **5/5**; JVM: launcher **34**, bridge **34**, hook **21 legacy + 21 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **50/50**, hook **82/82**,
  provider **2/2** (**134 total**). Hook cases include single-snapshot HOME/app admission,
  cached-UID caller validation, and Shell queue cancellation/recovery behavior.
* Installer tests, both LSPosed variants, Android builds/tests/lint, ARM64/x86_64 native
  libraries, APK signatures, zip alignment, KernelSU payload and checksums passed.
* Installer checks **11/11**; ZIP: `dist/Ioncher-0.1.22-dev-kernelsu.zip`
  (**4,949,849 bytes**), SHA-256
  `97b7738c7110893b9a6a4448334932ed1dbd525c758aa8be4fbb0b2b21b6d3b6`.
  A copy was placed in `/home/danya2271/Загрузки/Ioncher/`.

ADB exposed only `emulator-5580`, an AOSP 14 emulator without LSPosed injection; the
physical NE2213 was not connected. These tests verify build and logic contracts but do not
measure physical HOME-gesture latency or animation smoothness. Android 15–17 and OEM
behavior remain unverified. No universal gesture behavior or Trebuchet parity is claimed.

## 0.1.21-dev / protocol 14 / versionCode 23

Command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: ignored local file `out/dock-return/final-build-0.1.21.log`.

* Native CTest **5/5**; JVM tests: launcher **34**, bridge **34**, hook **20 legacy + 20 modern**.
* Android 14 / API 34 x86_64 instrumentation: launcher **50/50**, hook **68/68**, provider **2/2** (**120 total**).
* Tooling/installer tests **11/11**; Android APK/AAR builds, both LSPosed variants, lint,
  ARM64/x86_64 libraries, signatures, zip alignment and KernelSU payload checks passed.
  Existing lint/deprecation warnings remain.
* ZIP: `dist/Ioncher-0.1.21-dev-kernelsu.zip` (**4,946,061 bytes**), SHA-256
  `c8c1b62934334b0a50f4fe61652ecd99a863a997168dc102bffd3c7c6c45083e`. Companion hashes are in `dist/SHA256SUMS`.
  Generated APKs, diagnostic output and signing keys are ignored and are not committed.

The gesture adapter now uses actual fullscreen mode plus live task PiP configuration instead
of treating the `supportsPictureInPicture` manifest bit as an active PiP session. Unknown
metadata retains WMShell. Tests cover manifest-only declaration, configured auto-enter and
manual PiP metadata, pinned mode, and the provider HOME lifecycle. Return matching resolves
launcher aliases and verifies bounded exact live task components. The launcher dock and
workspace continue to submit the pressed icon's own bounds.

A temporary platform-signed probe loaded the production hook classes and passed real AOSP
14 task switching A -> B -> A -> B -> C -> B, manifest-only fullscreen classification,
configured manual/auto PiP classification, ordinary HOME auto-PiP, foreground HOME behind
a pinned overlay and fullscreen PiP expansion. Log: ignored
`out/dock-return/live-policy-probe/run.log`. The first probe run failed because its manual
video entered PiP while launching the auto-PiP video; the successful run keeps manual
parameter classification separate from PiP entry. The probe package was removed. This
validates real task metadata and platform HOME, not an injected interactive transition.

ADB listed only `emulator-5580`; it runs AOSP 14 without LSPosed injection. These tests do
not establish physical injected gesture visuals or OEM hidden-field behavior. The NE2213
(`915f38df`) is disconnected. Android 15–17 and OEM runtime remain unverified. No
Trebuchet parity or universal gesture support is claimed.

## 0.1.19-dev / protocol 14 / versionCode 21

Final source command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/dock-launch/release-check.log`.

* Native CTest **5/5**; JVM **100/100**; Android 14 / API 34 x86_64 instrumentation:
  launcher **50/50**, hook **65/65**, configured provider **2/2**; **117 total**.
* Tooling/installer **11/11**; Android builds, both hook flavors, lint, ARM64/x86_64
  libraries, APK signatures/alignment, KernelSU payload and distribution hashes passed.
  Existing DexKit/deprecation lint warnings remain.
* Output: `dist/Ioncher-0.1.19-dev-kernelsu.zip` (**4,944,976 bytes**), SHA-256
  `3ac2858e7f6433b385e3ba2cf5b131bb259870f0b2959c4604ed7fc63a276051`.

The regression fixture puts one app in both the workspace and dock, taps both real tile
listeners, and verifies that each makes the same SystemUI launch-admission call with the
pressed icon's distinct visible bounds. A separate SystemUI test verifies that declaring
PiP support does not exclude fullscreen openings, while fullscreen closes for such apps
retain the platform path. This validates the regression's cause and the launcher-to-bridge
contract; it does not exercise an injected transition on-device.

ADB listed only `emulator-5580`. It runs AOSP 14 without the LSPosed hook loaded; visual
launcher/SystemUI transition behavior and physical-device confirmation remain unverified.
The NE2213 (`915f38df`) is disconnected. Android 15–17 and OEM behavior remain unverified.

## 0.1.18-dev / protocol 14 / versionCode 20

Final source command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/pip-switch/final-check.log`.

* Native CTest **5/5**, independent of the Android SDK.
* JVM: launcher **34**, bridge **34**, hook **16 legacy + 16 modern**; **100 total**,
  no failures, errors or skipped tests.
* Android 14 / API 34 x86_64 instrumentation: launcher **49/49**, hook **64/64**,
  configured provider **2/2**; **115 total**, no failures.
* Tooling/installer **11/11**; all APK/AAR builds, both hook flavors, lint,
  ARM64/x86_64 libraries, matching signers, zip alignment, KernelSU payload and
  distribution hash checks passed. Existing lint/deprecation warnings remain.
* Output: `dist/Ioncher-0.1.18-dev-kernelsu.zip` (**4,948,554 bytes**), companion
  APKs and `dist/SHA256SUMS`. ZIP SHA-256:
  `e433918c10c12258a0b4311daa5c72cba89062288bf01cab05201d95e5bebc2f`.
  Generated artifacts, diagnostic logs and temporary signing keys remain ignored.

Regressions cover stable quick-switch neighbours after MRU promotion and long pauses,
opposite gestures queued before focus acknowledgement, repeated directions, bounded
queues, timeout/client-loss/manual-focus recovery and stale acknowledgement rejection.
Android fixtures cover ignoring pinned overlays when finding the fullscreen gesture
owner, unsupported/saturated inventories, platform PiP policy and capability-free
gesture cleanup. Additional tests exercise Shell-local ordinary window motion and
retargeting without launcher frame replies, the shared trajectory, overlapping launch
joins, HOME blur-window cleanup and slow-hold/jitter gesture decisions.

An earlier full run failed before drag input because the library's first icon was not
yet visible in `WorkspaceDragTest`. The isolated test passed; the fixture now waits
up to four seconds for drawer progress and icon visibility instead of assuming a fixed
delay is sufficient. The final full run above passed both drag tests. An earlier
foreground fixture also hit hidden-field restrictions in app instrumentation; it now
supplies synthetic public task metadata without changing Android hidden-API policy.

A platform-signed temporary probe loaded the production `TaskCatalogue`,
`QuickSwitchController`, `ForegroundTasks` and `PipTaskPolicy` classes into a separate
test application. On real AOSP 14 tasks it passed **A -> B -> A -> B -> C -> B**,
ordinary HOME auto-PiP, focused HOME selection behind the pinned overlay and expansion
through ordinary task resume. Successful output: `out/pip-switch/probe-expand.log`.
Earlier attempts raced video resume or PiP entry and failed; the successful probe
waited for video resume and PiP entry before requesting fullscreen expansion. The
temporary probe package was removed and Ioncher remains selected HOME.

This probe did not install LSPosed hooks, replay the actual provider gesture path or
validate a recents-controller-to-HOME PiP handoff. Horizontal switching remains
release-triggered, without finger-tracked two-window motion. Physical blur cost,
rapid launch/return visuals, lock/unlock recovery and Android 15–17/OEM runtime remain
unverified. ADB listed only `emulator-5580`; the NE2213 (`915f38df`) was disconnected.
**0.1.18 was not installed or tested on the phone.** See `docs/COMPATIBILITY.md`.

## 0.1.17-dev / protocol 13 / versionCode 19

Final source command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/overview-repair/release-check.log`.

* Native CTest **5/5**, independent of the Android SDK.
* JVM: launcher **33**, bridge **31**, hook **12 legacy + 12 modern**; **88 total**,
  no failures or errors.
* Android 14 / API 34 x86_64 instrumentation: launcher **48/48**, hook **55/55**,
  configured provider **2/2**; **105 total**, no failures.
* Tooling/installer **11/11**; all APK/AAR builds, both hook flavors, lint, ARM64/x86_64
  native libraries, matching signers, zip alignment, KernelSU payload and distribution
  hashes passed. Existing lint/deprecation warnings remain.
* Output: `dist/Ioncher-0.1.17-dev-kernelsu.zip` (**4,933,341 bytes**), all companion
  APKs and `dist/SHA256SUMS`. Generated artifacts and diagnostics remain ignored.

Added regressions verify directional scale/layer/offset continuity and newer-right card
geometry, forwarded HOME taps during Shell-owned return and joined launches, app-origin
catalogue selection of a task without a live leash, stale-catalogue rejection, and a
same-session expanded-window handoff while the main looper is delayed. The latter
asserts the old inventory is not finished before the new two-window handoff is installed.

Five new production-motion instrumentation cases cover independent close/open frames,
third-launch retargeting, A -> B -> A pose reuse and layer ordering, catching an opening
window to close to its icon, missing/cancelled launch recovery, exactly-once endpoint
acknowledgement, and holding a joined opening to transfer both current poses to overview.
These tests run real motion/session UI classes with synthetic metadata/surface fixtures;
they do not prove end-to-end LSPosed interception or actual WMShell merge/visibility/input
ordering. The task catalogue API, custom horizontal resources, per-task artwork and HOME
dispatch after NEW_TASK completion still need a production-device gesture run.

ADB listed only `emulator-5580`. The physical NE2213 (`915f38df`) was disconnected;
this build was **not installed or verified on the phone**. No new physical frame-time,
unlock recovery, Android 15–17 or OEM result is claimed. Horizontal quick switch remains
release-triggered; snapshot-only task selection still uses platform resume after Shell
finish. See `docs/COMPATIBILITY.md` for remaining limitations and fallback boundaries.

## 0.1.16-dev / protocol 12 / versionCode 18

Final source command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/quickswitch-recovery/release-check.log`.
This revision also includes the previously uncommitted 0.1.15 recovery/reopen work.

* Host native CTest **5/5**, with no Android SDK dependency for the math core.
* JVM: launcher **32**, bridge **31**, hook **12 legacy + 12 modern**; **87 total**,
  no failures or errors.
* Android 14 / API 34 x86_64 instrumentation: launcher **48/48**, hook **50/50**,
  configured provider **2/2**; **100 total**, no failures.
* Tooling/installer **11/11**, all Android builds/lint, legacy/API 82 and modern/API 101
  hook variants, ARM64/x86_64 libraries, APK/AAR packaging, signatures, alignment and
  KernelSU payload/hash checks passed. Existing lint warnings remain.
* Output: `dist/Ioncher-0.1.16-dev-kernelsu.zip`; final distribution checksums are in
  `dist/SHA256SUMS`. Artifacts, diagnostic logs, temporary probes and keys are ignored.

The physical Android 14 NE2213's 0.1.15 SystemUI logs show repeated five-second
configured-provider timeouts and restoration to stock. Its service inventory also
contains retained Launcher3 RecentsActivity bindings. A live AOSP 14 SystemUI probe
reproduced the old gate refusing a dormant stock TouchInteractionService record:
`pid=0`, not started/restarting, one non-auto-create client connection. InputDispatcher
already reported no competing gesture channel. An initial diagnostic probe bypassed
only that service gate to isolate the failure; it is not production-path validation.

The final source distinguishes this dormant record from running/started/restarting
services and still requires the complete bounded InputDispatcher proof. Four new
Android regression tests cover that distinction. The final platform-signed temporary
probe loaded the production hook APK into real AOSP 14 SystemUI and passed **three**
redirect -> endpoint initialization -> stock-service check -> InputDispatcher proof ->
owned input channel creation -> rollback -> reacquire cycles. No service or input
proof gate was bypassed in this final run. Output:
`out/quickswitch-recovery/probe-final.log`. The probe invokes lifecycle methods directly;
it does not install LSPosed hooks or exercise actual input gestures/root-overlay churn.

Three subsequent automatic-tick probe attempts did not reach redirection. Diagnostics
confirmed launcher Binder/capabilities, recents readiness, selected HOME, primary user
and gesture-navigation mode, but the instrumented SystemUI reported
`KeyguardManager.isKeyguardLocked()=true`, including after shell dismissal. The keyguard
gate correctly refused ownership. These attempts **did not validate automatic lock/unlock
recovery**. Their output is in `out/quickswitch-recovery/probe-auto*.log`. The emulator's
original preference file was restored and it was rebooted after SystemUI instrumentation.

The pending 0.1.15 changes additionally have JVM tests for atomic launch/claim arbitration
(200 concurrent races), inherited Shell pose and repeated close/reopen curves at
60/90/120 Hz. Android fixtures cover bound-but-disconnected bridge recovery, repeated
Shell HOME/open/HOME reversals, rejected reopen claims and endpoint ownership. Synthetic
fixtures do not establish real compositor continuity or physical frame pacing.

All four 0.1.15 packages (versionCode 17, protocol 12) were previously installed on
NE2213 and the loaded LSPosed APK path matched. That installed version still exhibited
the reported timeout loop. During this investigation the phone disconnected from ADB
before 0.1.16 installation. No claim is made that the current fix is installed or that
physical gestures are restored. Physical lock/unlock recovery, interrupted app visuals,
blur cost, root watcher interactions and Android 15–17/OEM behavior remain unverified.

The version-specific records below are historical.

## 0.1.14-dev / protocol 11 / versionCode 16

Final command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/shell-motion-followup-release.log`.

* Host native CTest **5/5**, without an Android SDK dependency for the math core.
* JVM: launcher **28**, bridge **31**, hook **8 legacy + 8 modern**; **75 total**.
* Android 14 / API 34 x86_64 instrumentation: launcher **48/48**, hook **43/43**,
  configured provider **2/2**; **93 total**, no failures.
* Tooling/installer **11/11**, all Android builds/lint, both hook entry-point variants,
  ARM64/x86_64 libraries, APK/AAR packaging, signatures, alignment and payload/hash checks
  passed. Existing lint warnings remain.
* Output: `dist/Ioncher-0.1.14-dev-kernelsu.zip` (**4,899,185 bytes**).

Shell now owns finger/HOME motion without launcher frame replies. Tests cover local
movement while no launcher frames are supplied, one-time explicit RECENTS takeover,
exact inherited first pose, catch of an in-progress return, serialization of catch with
frame publication, duplicate endpoint acknowledgements, and no competing launcher writer.
Blocked UI tests verify that a finished session cannot later show stale overview and that
an older completion cannot erase its successor's pending takeover. Native/JVM tests
cover directional HOME velocity bounds, non-inverted geometry, 140–260 ms native timing
and the 380 ms opening bound. These checks use synthetic targets and controller fixtures;
they do not establish actual compositor pixels, sustained frame pacing or iOS parity.

The final ZIP was installed successfully on NE2213 / Android 14 / API 34 via KernelSU
Next. Launcher/hook installed hashes match the final artifacts. The first boot injected
the preceding hook before `service.sh` updated its APK. After a second reboot, LSPosed's
load path matched the final hook. Same-signer `adb install -r` refreshed stale PackageManager
provider/overlay metadata; all four active packages report 0.1.14 / versionCode 16.
HOME selection and workspace were preserved. Local installation output is saved in
`out/shell-motion-phone-install.log`.

Real physical HOME events observed after the first boot used the earlier 0.1.14 hook:
`shellMotion=true`, first frame **56–104 ms after admission**, and completion through
`shell-home-commit`. These diagnostics exclude input before admission and are not
end-to-end touch-latency measurements. They predate the final direct-frame/catch/handoff
follow-up and must not be presented as its runtime validation. After final injection the
phone was keyguard-locked. Final unlocked gestures, interrupted launch/return visuals,
blur cost, sustained pacing and Android 15–17/OEM runtime remain unverified.

The version-specific records below are historical.

## 0.1.13-dev / protocol 10 / versionCode 15

Final command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
Full output: local ignored `out/gesture-reversal-release-check.log`.

* Host native CTest **5/5**, no SDK needed for the math core.
* JVM: launcher **27**, bridge **29**, hook **5 legacy + 5 modern**; **66 total**, no failures.
* Android 14 / API 34 x86_64 instrumentation: launcher **47/47**, hook **39/39**,
  configured Quickstep provider **2/2**; **88 total**, no failures.
* Tooling/installer **11/11**, Android build and lint passed. Existing lint warnings remain.
* Both hook variants, ARM64/x86_64 libraries, launcher/provider/config APKs, test APKs
  and bridge AAR built. Entry-point separation, APK signatures/alignment, KernelSU
  payload checksums/modes and distribution hashes passed.
* Output: `dist/Ioncher-0.1.13-dev-kernelsu.zip` (**4,885,650 bytes**).

The new mid-launch HOME regression supplies an intermediate pose and velocity to the
actual launcher recents animator on Android. Its first submitted frame retains bounds,
alpha, depth and corners. A layout callback before finger motion must not interpret depth
as gesture progress. HOME reaches the exact icon/depth endpoint and waits for a frame
acknowledgement before finishing. JVM tests cover inherited pose across launch stages and
60/90/120 Hz sampling, carried velocity, exact 340 ms closure and extreme pinching velocity
without inverted dimensions. These are animation/session tests, not physical input QA.

Another Android test retargets a window while its old endpoint acknowledgement is withheld.
The next trajectory starts and a late acknowledgement cannot finish it. The group barrier
runs 200 child retirements without releasing the playing root early. The high-resolution
preview test parcels an immutable 900x1800 shared bitmap with less than 64 KiB of inline
Parcel data and verifies pixel integrity/acceptance. Pager tests cover denser leftward
stack overlap. All earlier launcher safety/gesture suites remain passing.

A temporary platform-signed probe inside actual AOSP14 SystemUI validated the exact
`Transitions.onMerged` / `ActiveTransition.mToken,mFinishT` and five-argument
`TransitionUtil.newTarget` contracts. It copied a surface capability locally, exercised
numeric pose copying, applied retained geometry and restored it through real
SurfaceControl transactions. The probe passed before the final layout/progress and
initial-frame refinements; the final source passed the full build above. The emulator
was rebooted after SystemUI instrumentation. Probes/keys/APKs stay under ignored `out/`.

Only `emulator-5580` was connected. No final build was installed on the physical NE2213.
No complete production LSPosed launch -> interrupted gesture -> HOME surface trace was
captured. Earlier real-WMShell harness attempts were keyguard-gated. End-to-end Shell
ownership/hook callbacks, wallpaper/blur continuity, rapid real input, physical pacing,
Android 15–17 and OEM runtime remain unverified. The retained-pose path has a checked
contract gate and restores platform state on missing contracts or failure. It is not
proof of iOS/Trebuchet parity or universal gesture support.

The version-specific records below are historical.

## 0.1.12-dev / protocol 9 / versionCode 14

Final command: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
The final run completed after rebooting the Android 14 / API 34 x86_64 emulator:

* Host CTest **5/5**, no Android SDK required for the native core.
* JVM: launcher **25**, bridge **27**, hook **4 legacy + 4 modern**; **60 total**, no failures.
* Android instrumentation: launcher **44/44**, hook **39/39**, configured provider **2/2**.
* Tooling/installer **11/11**, Android lint with zero errors (existing warnings remain),
  both hook variants, ARM64/x86_64 native libraries, launcher/provider/config APKs and
  bridge AAR built successfully.
* KernelSU ZIP payload checksums, script modes, APK entry-point separation, minimum SDK,
  matching signing certificates, ZIP alignment and all distribution hashes passed.
  Output: `dist/Ioncher-0.1.12-dev-kernelsu.zip`.

The overview revision is covered by real View touch streams: empty-space tap and bottom
HOME swipe exit live/history panels, older cards overlap to the left, front/exposed-card
selection matches the visible stack, snapping can be interrupted, and upward history
removal is exactly once. Returning panels reject interception and forwarded consumer
input reaches an underlying HOME element before the panel is removed. Settled history
accepts the system HOME request. A FIFO Shell-controller fixture verifies that a new HOME
launch waits for recents cleanup/admission release; it is not a real merged-transition test.

Window/JNI tests cover independent task clocks, carried pose/velocity on reversal, exact
terminal icon bounds and compositor acknowledgement gating. Opening uses a 4.1 Hz spring
and early content reveal; quadratic closure remains 340 ms. Shared backdrop ownership,
HOME retreat and wallpaper-wrapper scale are applied by SystemUI. These tests establish
functional/state behavior rather than physical smoothness.

A separate platform-signed, temporary instrumentation probe in the actual SystemUI process
successfully exercised the private `setBlurRegions` path through real SurfaceControl
transactions: capped 96px radius remained fixed while smoothstep opacity advanced and
reversed. The emulator was rebooted afterward. This verifies API invocation and channel
values, not visual output, GPU cost or frame pacing. A regular hook test APK cannot access
these hidden methods; that unsuccessful experiment is not counted among the passing tests.
Probe APKs and platform test keys remain under ignored `out/` only.

The configured Quickstep service, framework config overlay, system payload mounts,
authenticated versioned endpoint, original input disposal proof and rollback are part of
this revision. Provider health-dump crash recovery is covered by repeated ActivityManager
dumps. API 34/35/36/37 wire contracts are instrumented on API 34; API 37 still uses the
API 36 candidate. Assistant/taskbar/display callbacks remain incomplete.

Only the Android 14 emulator was connected during this final revision; no final APK/ZIP
was installed on the physical NE2213. Earlier SystemUI harness attempts were keyguard-gated
and do not validate current production window merges. End-to-end physical LSPosed gestures,
close/open surface concurrency, frame pacing, OEM/live-wallpaper blur, mount coexistence,
OTA behavior and Android 15–17 runtime remain unverified. App-origin live targets and HOME
history are still separate. No iOS/Trebuchet parity or universal gesture support is claimed.

The version-specific records below are historical.

# Verification — 2026-12-05

## Recents cancellation and handoff safety follow-up

* Pending Shell recents cancellation now matches the controller to this session's exact
  runner Binder; missing, ambiguous, unknown or oversized contracts fail closed. A
  cancellation queued before Shell starts is checked again before the start request,
  and late callbacks cannot invoke a second finish. Session cleanup is idempotent and
  ordered behind Shell cleanup.
* Added host C++ handoff-policy tests and Android contract tests. The native policy is
  intentionally not connected to provider switching: no new input monitor is started,
  no standalone Quickstep claim is advertised, and HOME/stock input stay unchanged.
* The Android 14 emulator's optimized SystemUI contract was inspected from its DEX:
  `RecentsController.cancel(String, boolean, boolean)` is accepted in addition to the
  source-order form. Hidden `SurfaceControl.Transaction` lookup now uses declared-method
  traversal for the API 34 runtime. Final validation: host CTest **4/4**, launcher
  instrumentation **32/32**, hook instrumentation **19/19**, 27 bridge and 17 launcher
  JVM tests, lint, packaging and artifact verification passed on `emulator-5580`
  with `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests`.
  A platform-signed isolated probe
  also exercised the live API 34 WMShell handler: exact-runner cancellation, repeated
  cancellation idempotence and surface-method lookup all passed; no window transition
  or provider switch was left active.
* These checks do not establish physical gesture smoothness, standalone Quickstep
  support, Trebuchet parity or Android 15–17 runtime compatibility. The physical phone
  was not updated or reconfigured during this follow-up.

## Native geometry/JNI integration follow-up

* The C++ core now owns deterministic window-frame, crop-pose, finger-following and
  settlement calculations; Kotlin/SystemUI still schedule and apply those frames.
  Reusable thread-local scratch arrays avoid allocating geometry input/output arrays
  on each recents frame. A missing JNI symbol disables the backend and uses Java math.
* Added Android instrumentation that requires the `ioncher` JNI library to load,
  compares native and Java window/pose/card/settlement results across sampled curves,
  and verifies invalid input does not disable JNI. This closes the gap where ordinary
  tests could silently exercise only the Java fallback.
* `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests` passed after this change:
  host CTest 2/2; 24 bridge and 17 launcher JVM tests; 29 launcher instrumentation
  tests (including all 3 JNI tests); 9 hook instrumentation tests; 11 installer/tool
  tests; launcher, bridge and legacy/modern hook builds; lint; KernelSU packaging,
  signer/alignment verification and artifact hashes. Existing DexKit lint warning
  remains; Android/Kotlin build completed successfully.

## Native gesture and batched-recents follow-up

* Added C++ gesture-policy state, timing/reveal and overview geometry, plus one batched
  JNI frame calculation for up to 32 tasks. Surface bounds/alpha/radius/depth no longer
  require a collection of per-task Kotlin math objects. Each APK process gets its own
  `libioncher.so`; this does not make the launcher an OS Quickstep provider.
* Host CTest: **3/3 passed**. Launcher Android 14 x86_64 emulator instrumentation:
  **32/32 passed**, including JNI parity for 1/2/32 task batches, gesture-state parity,
  fallback continuity and timing/geometry entry points. The same full suite run on the
  connected NE2213 was not valid as device evidence: 7 existing tests depending on
  emulator SurfaceView/UIAutomator setup failed (missing test SurfaceControl, occluded
  workspace layout, drag UI); JNI tests themselves passed. Do not count that phone run
  as a clean regression run.
* Fixed a backend mismatch at the final task-selection frame: the Java fallback
  moved unselected cards to their destination at progress=1 while C++ kept them frozen.
  Host/JVM regressions now deliberately supply distinct unselected destinations.
* `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests` completed successfully:
  host CTest **3/3**, launcher instrumentation **32/32**, hook instrumentation **10/10**
  (including the hook APK native gesture backend), JVM tests, ARM64/x86_64 launcher
  and legacy/modern hook builds, lint, 11 tooling tests, KernelSU packaging, APK
  signer/alignment validation and all artifact hashes. Android 15–17 are not
  runtime-tested. Existing Quickstep still supplies gesture ownership; no standalone
  provider or LSPosed scope switch has been performed on the physical phone.
* AOSP source review of Android 14/15 `OverviewProxyService` and Android 16/17
  `LauncherProxyService` confirmed `MATCH_SYSTEM_ONLY` Quickstep service resolution.
  AOSP Android 14 declares `STATUS_BAR_SERVICE` signature-only; Android 15–17 add a
  system-only `recents` permission flag. Thus a regular HOME APK cannot become a
  system provider by changing its HOME role or by simply changing SystemUI's intent.
  No prototype was enabled or installed. Existing SystemUI-owned Quickstep and its
  input monitor remain unchanged; see COMPATIBILITY.md.

## Version 0.1.9-dev backdrop/recents revision (protocol 6, versionCode 11)

* User feedback rejected 0.1.8 visual behavior. The working changes from that revision
  are included and corrected; its successful completion logs were not visual QA.
* Fixed missing launch blur when wallpaper is not a separate transition target,
  removed platform zoom frame calls, main-thread recents geometry/IPC and label lookup,
  abrupt resting-release speed, nearly stationary finger tracking, and return admission
  rejecting dock icons outside an application's inset bounds.
* `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests` passed: native CTest,
  **20 bridge + 17 launcher JVM tests**, **26 launcher + 9 hook instrumentation tests**,
  11 tooling tests, launcher and both API82/API101 builds, lint and packaging/signature,
  alignment and SHA-256 checks. Warnings for private API/DexKit remain.
* New tests exercise a return icon below app bounds, a separate recents frame clock
  that continues for at least six frames and finishes while main is blocked 650ms,
  stopped-start window timing and bottom-edge finger following. Existing tests check
  card selection, ignoring layout retargeting and waiting for the terminal commit.
* Real Android 14 WMShell harness completed launch/return around 455/446ms and scripted
  HOME, CANCEL, overview -> HOME and overview -> app with fallback=false. Focus was
  correct after each; SurfaceFlinger had no remaining animation layers.
* Intermediate SurfaceFlinger samples now confirm launch blur 10..58px, HOME scale
  1.00 -> .93, wallpaper scale 2.06 -> 1.89, and progressive app geometry. Gesture HOME
  included 16 sampled positions, blur 0..39px, icon alpha .003/.390/.835 and the actual
  192x192 buffered artwork under its container. Dumps are deliberately ignored in out/.
* The platform-signed harness registers a test transition handler; it is not real
  LSPosed injection or physical finger/120Hz/visual QA. Only the Android 14 emulator
  is connected. Android 15–17 and OEM/live wallpaper behavior remain unverified.


## Version 0.1.7-dev motion/placement revision (protocol 5, versionCode 9)

* The previous unfinished 0.1.6 work is included: authenticated launch tickets, the
  installed default-handler window adapter, direction-locked Quickstep relay and both
  API82/API101 flavors. Protocol 5 deliberately rejects older companion APKs.
* Found/fixed causes behind the reported behavior: launch depth changed wallpaper X/Y;
  hidden HOME View visibility lost recents icon destinations; card geometry changed
  between publication and first layout; window animation ran on the ViewRoot main
  queue and timed out during cold launch; library long press opened only a menu.
* Host JVM tests cover Bézier/Hermite monotonic curves and endpoint speeds, shared
  overview geometry, release continuity/uniform crop, and sparse workspace placement.
* `./build.sh --device-tests` passed on Android 14 x86_64: native CTest,
  **20 bridge + 12 launcher JVM tests**, **22 launcher instrumentation tests** and
  **8 hook instrumentation tests**, 11 installer/tool tests, legacy/modern builds,
  lint, APK signers/alignment and KernelSU hashes. The cancellation drag test confirms
  an out-of-grid drop changes no workspace data. Lint retains private-API/DexKit warnings.
* Android 14 x86_64: the long-press/drop instrumentation injects actual touch events,
  drops a library app into a selected row/column, checks no duplicate and reloads the
  saved position after Activity recreation. Card pre/post-layout bounds and finite
  motion completion also passed individually. A worker-clock regression blocks the UI
  looper to ensure window frames are not starved.
* A platform-test-signed instrumentation handler ran the real Android 14 WMShell
  transition controller and authenticated launcher IPC. Before the worker fix, app
  open ended with TIMEOUT and logs showed ~50 missed UI frames. After the fix, opening
  completed in ~440 ms and return in ~400 ms, both reason=FINISHED.
* Scripted real-Launcher3-UID HOME, CANCEL and RECENTS -> HOME sessions completed through
  reason=client-finish. CANCEL returned actual window focus to Settings. No Ioncher
  animation wrapper layers remained afterward. Harness sources and test signing keys
  stay under ignored out/; they are not included in distribution artifacts.
* These Shell harnesses register a temporary handler; they do not exercise actual Xposed
  injection. Fixture tests invoke recorded callbacks rather than actual ART hooks. No
  physical-device animation quality, frame-time or Trebuchet/Vivo/OnePlus/iOS parity is
  claimed. The physical phone is absent from ADB during this revision.
* build.sh --device-tests installs with -r, checks JUnit plus instrumentation success,
  and never uninstalls the HOME app. Full reports are saved under out/device-tests/.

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
The recents prototype lacks full task history and dismissal; horizontal quick switch
is left to the stock deferred consumer and still needs physical gesture validation.
It currently retains live sessions for at most 15 seconds, then cancels back to the
app; leaving overview open indefinitely is not supported. Custom app-open/return callbacks were exercised in the Shell harness;
PiP/split/keyguard stress, rotation and client death during real Xposed ownership,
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

## 0.1.10-dev standalone input provider (2026-12-07, protocol 7)

The new provider has real Android effects around the C++ ownership policy. It defaults
off and remains experimental. Normal HOME/default relay are preserved.

A temporary two-process probe in ignored out/provider-probe ran in real AOSP14 x86_64
Launcher3 and initialized SystemUI processes. The launcher relayed the authenticated
stock control capability. SystemUI called suspendInput and received a positive disposal
acknowledgement, created ProviderInput's own framework monitor and overview channel,
disposed them, then received a positive resumeInput acknowledgement. The active input
inventory had SystemUI UID 10117 owning Ioncher Quickstep and edge-swipe, no Launcher3
swipe-up monitor, and a recents_animation_input_consumer. Logs recorded successful stock
restoration; probe termination then removed instrumentation processes, so post-termination
input inventory alone is not evidence of a persistent restored monitor. Emulator reboot
returned to ordinary SystemUI/Launcher3 afterward. No physical phone was connected.

Initial probes found and corrected two real optimized-ROM differences: stripped
IOverviewProxy declarations/direct Stub.Proxy calls, and absent InputConsumerController
plus inlined InputMonitorCompat methods. The runtime now supports Recents facade routing
and direct framework channel creation. The automatic policy was correctly gated by
keyguard during instrumentation; successful direct channel testing did not bypass or
validate the production keyguard admission path. LSPosed was not injected by the harness.

New device tests cover JNI ownership ordering/refusal/timeouts/closed handles, stock
teardown/recreation suppression/restore, stale owner generations, multi-display and
running-recents rejection, non-SystemUI callers, overview flag-width validation, Binder
identity preservation, and drain acknowledgement only after Shell cleanup. Packaging
checks require the provider classes and handoff JNI symbol for both supported ABIs.

Outstanding: actual LSPosed callbacks, real-finger pilfer/input acknowledgement under load,
full app -> overview -> app/HOME cycle, quick switch, full task history/dismissal,
overview from HOME, OEM variants and Android 15–17 runtime tests. This revision does not
establish iOS-level animation quality or Trebuchet parity.

Final validation for version 0.1.10-dev:

* ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests completed successfully.
* Native CTest: 4/4 suites. JVM: 27 bridge tests, 17 launcher tests, zero failures.
* Android 14 x86_64 instrumentation: 32/32 launcher, 29/29 hook tests passed.
* Lint: launcher, bridge, legacy hook and modern hook passed.
* Tooling/installer unit tests: 11/11 passed. Both hook variants and both native ABIs built.
* KernelSU ZIP, signatures, 16KB alignment, provider classes, JNI exports and all SHA-256
  checks passed. Outputs are in ignored dist/, including Ioncher-0.1.10-dev-kernelsu.zip.
* Full stock-process death/restart during active ownership, missing acknowledgement recovery
  and real LSPosed service callbacks remain unverified. Watchdog blocking can require reboot.

## 0.1.11-dev build and HOME history (2026-12-07, protocol 8)

`ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests` completed successfully on
the Android 14 x86_64 emulator. The launcher and legacy hook were updated with `adb
install -r`; no physical phone was connected.

* Host CTest: 5/5 suites, including native direction locking and switch-release decisions.
* JVM: 27 bridge and 17 launcher tests, zero failures/errors/skips.
* Android instrumentation: 36/36 launcher and 36/36 legacy-hook tests.
* New history tests cover empty sessions, exclusion while live recents is active,
  catalogue-bound selection, single pending launch, removal, lazy thumbnail request
  deduplication, rejected oversized/mismatched images and stale generation callbacks.
* New hook tests cover JNI direction lock, both switch directions, fling/pause/reverse,
  cancelled/stale releases and invalid geometry. Task-order tests cover reversal after
  MRU changes, removed tasks, boundaries, cache expiry, foreground changes and bad inputs.
* All four Android lint tasks, 11 tooling/installer tests and packaging checks passed.
  Both hook variants and native arm64-v8a/x86_64 libraries built. Artifact verification
  additionally requires history/provider classes and both navigation JNI exports.
* `dist/Ioncher-0.1.11-dev-kernelsu.zip`, launcher, legacy/API 82 hook, modern/API 101 hook,
  test APKs and bridge AAR were packaged. Matching signers, 16KB zip alignment, ZIP
  payload hashes and `dist/SHA256SUMS` all passed.

These tests exercise the history UI lifecycle and decision contracts; they do not
exercise privileged TaskCatalogue access from a real injected SystemUI, platform
snapshot contents, task launch/dismissal permissions, actual LSPosed gestures or visual
frame pacing. Android 15–17 and OEM runtime behavior remain unverified. HOME history
is separate from the existing live app-origin recents session. Horizontal task switching
uses a platform transition; interactive movement of two live task windows is outstanding.
The own-provider setting remains off by default. Both APKs must be updated together
because protocol 8 rejects protocol 7 and older peers.
