# Ioncher

Android 15 / 16 / 17 launcher with a native animation core and an optional
LSPosed SystemUI adapter. **Early development, not a finished Quickstep replacement.**

## Design

* `launcher`: Kotlin HOME app, LauncherApps, native Android widget hosting,
  accessible icons and C++ spring animations / GLES3 backdrop.
* `native`: frame-rate-independent analytic springs; host-testable without Android.
* `bridge-api`: versioned AIDL boundary. SystemUI owns transition completion.
* `systemui-hook`: modern libxposed API 101, DexKit discovery, SystemUI-only scope,
  observation by default. Opt-in experimental single-app HOME animation with
  Binder surfaces, cancellation and watchdog. No system_server hooks or SELinux edits.
* `packaging/kernelsu`: optional APK installer, not a substitute for LSPosed/Zygisk.

The goal is iOS-like responsiveness, not copying Apple's assets. 120 FPS depends on
the display, thermal state, renderer, ROM and scheduling; it is not guaranteed by root.

## Build

JDK 17+, SDK 37, build-tools 36.0.0+, NDK 27.3.13750724 and CMake 4.1.2.
Put `sdk.dir=/absolute/path/to/Android/Sdk` in untracked `local.properties`.

```sh
./gradlew :launcher:assembleDebug :systemui-hook:assembleDebug
./gradlew :bridge-api:testDebugUnitTest :launcher:lintDebug :systemui-hook:lintDebug
# With a connected Android 15+ emulator/device:
./gradlew :launcher:connectedDebugAndroidTest
cmake -S native -B out/native -G Ninja
cmake --build out/native && ctest --test-dir out/native --output-on-failure
python3 tools/package_module.py
```

See [architecture](docs/ARCHITECTURE.md), [compatibility](docs/COMPATIBILITY.md),
and [device testing](docs/DEVICE_TESTING.md). Actual test results and known issues
are in [verification](docs/VERIFICATION.md). Debug builds must not be distributed
as production releases; configure your own release signing before publishing.

## Install development builds

Install the two APKs from `dist/` or use the optional KernelSU ZIP. Select Ioncher
through Android's HOME role picker. In an API 101+ LSPosed runtime, enable the
SystemUI Bridge with scope **only** `com.android.systemui`, then restart/reboot.
Observation is the default. The experimental HOME animation is an explicit setting
and still requires rooted-device testing. Global gesture navigation and custom
Recents are not implemented; this project does not yet replace Quickstep.
