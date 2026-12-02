# Verification — 2026-12-02

## Executed locally

* Version **0.1.2-dev**, JDK 21, Gradle 9.3.1, Android Gradle Plugin 9.1.1,
  compile/target SDK 37, min SDK **34**.
* The saved executable `build.sh` completed successfully with `--device-tests` on
  `emulator-5580` (AOSP Android 14 / API 34, x86_64). It built the launcher, both
  legacy and modern bridge APKs, instrumentation APK and bridge AAR, and packaged
  `dist/Ioncher-0.1.2-dev-kernelsu.zip`.
* Android native libraries built for `arm64-v8a` and `x86_64` using NDK 27.3.13750724.
* Host CMake/CTest passed: refresh-rate equivalence, momentum on interruption,
  under/critical/over damping, convergence, invalid inputs and long pause.
* Four JVM unit tests passed: protocol bounds/capabilities, deferred completion and
  concurrent finish/death/timeout exactly-once gate.
* Android lint for the launcher, bridge API and **both hook flavors** passed with
  **zero errors**. Warnings remain; API version upgrades were not applied automatically.
* **Six instrumentation tests passed on AOSP Android 14 / API 34 x86_64**:
  HOME startup with native library; real app enumeration and icons; native spring
  completion on Choreographer; non-SystemUI app UID rejected at the Binder API;
  sparse upward drag opens the library; real-catalog search filters and restores
  the empty state correctly.
* On an earlier revision, four instrumentation tests passed on
  **AOSP Android 16 / API 36 x86_64**:
  HOME startup with native library; native spring completion on Choreographer;
  non-SystemUI app UID rejected at the Binder API; sparse upward drag opens a
  visible library panel.
* Android 14 manual checks: APK installation, HOME launch, app enumeration,
  opening/closing the grouped settings sheet and light library. UIAutomator
  reported icon/label bounds, settings rows and the editable search field.
  A real folder was created from Calendar and Camera, opened as an icon grid,
  then ungrouped successfully; recent crash logs contained no Ioncher entries.
* `tools/verify_artifacts.py` passed: `apksigner` signatures match for launcher and
  both bridges; `zipalign -c -P 16 4` passed; all three APKs declare min SDK 34.
  The legacy APK has `assets/xposed_init`, Xposed minimum 82 and SystemUI scope,
  with no modern entry point/API references. The modern APK has the API 101
  metadata and no legacy entry point/API references. Both entry classes exist in DEX.
* ShellCheck passed for `build.sh` and KernelSU scripts. Five installer tests passed,
  including SDK 34–37 with both supported ABIs, invalid/unsupported SDKs and ABIs,
  and missing APK payload. ZIP CRCs, payload SHA-256 hashes, script executable modes
  and every output in `dist/SHA256SUMS` passed verification.

## Not yet established

No LSPosed runtime is installed in this emulator. Neither legacy/modern SystemUI injection nor
experimental HOME SurfaceControl handoff has been exercised. Android 15/17 runtime
tests, ARM hardware, OEM compatibility, PiP/split/keyguard interaction under hooks,
work profiles, widget provider configuration, a fresh run of this UI on Android 16
and real 120 Hz frame-time measurements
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
./build.sh
ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests
```
