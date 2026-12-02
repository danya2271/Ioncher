# Verification — 2026-12-02

## Executed locally

* JDK 21, Gradle 9.3.1, Android Gradle Plugin 9.1.1, compile/target SDK 37, min SDK 35.
* `:launcher:assembleDebug` and `:systemui-hook:assembleDebug` successful.
* Android native libraries built for `arm64-v8a` and `x86_64` using NDK 27.3.13750724.
* Host CMake/CTest passed: refresh-rate equivalence, momentum on interruption,
  under/critical/over damping, convergence, invalid inputs and long pause.
* Four JVM unit tests passed: protocol bounds/capabilities, deferred completion and
  concurrent finish/death/timeout exactly-once gate.
* Android lint for all three modules passed with **zero errors**. Version-update
  warnings remain intentionally; libxposed 101 keeps compatibility with API 101 runtimes.
* Four instrumentation tests passed on **AOSP Android 16 / API 36 x86_64**:
  HOME startup with native library; native spring completion on Choreographer;
  non-SystemUI app UID rejected at the Binder API; sparse upward drag opens a
  visible library panel.
* Manual emulator checks: APK installation, HOME launch, app enumeration, opening
  the library and filtering to Clock; touchscreen swipe opens the library after
  the Activity has settled. No entries in the emulator's crash log.
* `apksigner verify` passed for both debug APKs; their signing certificates match.
* ShellCheck passed for KernelSU scripts. Package ZIP CRCs, SHA-256 payload hashes
  and executable script modes checked.

## Not yet established

No LSPosed runtime is installed in this emulator. Neither SystemUI injection nor
experimental HOME SurfaceControl handoff has been exercised. Android 15/17 runtime
tests, ARM hardware, OEM compatibility, PiP/split/keyguard interaction under hooks,
work profiles, widget provider configuration and real 120 Hz frame-time measurements
remain outstanding. A successful API 37 build is not evidence of Android 17 runtime
compatibility. Full Trebuchet parity and global interactive gestures are unfinished.
Known issue: the first ADB-injected swipe immediately following a cold Activity
launch did not reliably open the library. Repeating the swipe on the settled screen
worked. The sparse-event regression test passes; launch-transition input timing still
needs investigation on hardware.

Screenshots were captured locally, but this session could not display image inputs;
visual pixel QA is outstanding. UIAutomator hierarchy was inspected instead.

## Reproduce

```sh
cmake -S native -B out/native -G Ninja -DCMAKE_BUILD_TYPE=Debug
cmake --build out/native && ctest --test-dir out/native --output-on-failure
./gradlew :launcher:assembleDebug :systemui-hook:assembleDebug \
  :bridge-api:testDebugUnitTest :launcher:lintDebug :systemui-hook:lintDebug :bridge-api:lintDebug
./gradlew :launcher:connectedDebugAndroidTest
shellcheck -s sh packaging/kernelsu/*.sh
python3 tools/package_module.py
```
