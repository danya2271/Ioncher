# Ioncher

Android 14 / 15 / 16 / 17 launcher with a native animation core and an optional
LSPosed SystemUI adapter. **Early development, not a finished Quickstep replacement.**

## Design

* `launcher`: Kotlin HOME app, LauncherApps, native Android widget hosting,
  accessible platform icons, Android wallpaper and C++ spring animations.
* `native`: frame-rate-independent analytic springs; host-testable without Android.
* `bridge-api`: versioned AIDL boundary. SystemUI owns transition completion.
* `systemui-hook`: separate legacy Xposed API 82 (including LSPosed 1.9.2) and
  modern libxposed API 101 builds, DexKit discovery, SystemUI-only scope,
  observation by default. Opt-in experimental HOME and interactive recents paths
  with Binder surfaces, cancellation and watchdog. No system_server hooks or SELinux edits.
* `packaging/kernelsu`: optional APK installer, not a substitute for LSPosed/Zygisk.

The goal is iOS-like responsiveness, not copying Apple's assets. 120 FPS depends on
the display, thermal state, renderer, ROM and scheduling; it is not guaranteed by root.

## Build

JDK 17+, SDK 37, build-tools 36.0.0+, NDK 27.3.13750724 and CMake 4.1.2.
Put `sdk.dir=/absolute/path/to/Android/Sdk` in untracked `local.properties`,
or set `ANDROID_HOME`. Install host CMake, a C++ compiler, Python 3 and ShellCheck.

```sh
./build.sh
# With a connected Android 14+ emulator/device:
./build.sh --device-tests
# If multiple devices are connected:
ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests
```

The executable script builds both bridge variants, launcher APK, test APK and bridge
AAR; runs native/JVM tests, lint and installer tests; packages the KernelSU ZIP;
verifies APK signatures, alignment, entry-point isolation and SHA-256 hashes.
Outputs are saved in `dist/`. `./build.sh --help` describes the options.

See [architecture](docs/ARCHITECTURE.md), [compatibility](docs/COMPATIBILITY.md),
and [device testing](docs/DEVICE_TESTING.md). Actual test results and known issues
are in [verification](docs/VERIFICATION.md). Debug builds must not be distributed
as production releases; configure your own release signing before publishing.

## Install development builds

Install `dist/launcher.apk` and `dist/systemui-hook.apk` or use the optional KernelSU
ZIP. The default bridge is the **legacy** build for LSPosed 1.9.2 and other compatible
legacy Xposed runtimes. Select Ioncher through Android's HOME role picker. Enable
SystemUI Bridge with scope **only** `com.android.systemui`, then restart/reboot.
For a modern API 101+ runtime, `dist/systemui-hook-modern.apk` is available separately.
Both bridge variants share a package ID and signer: install only one at a time.
Zygisk release numbers and Xposed API levels are separate; Zygisk alone is not an
Xposed framework. The launcher also works without the bridge.
Observation is the default. «Системные жесты и Recents» enables an experimental
primary-display fullscreen gesture path. Legacy LSPosed injection, input-monitor
delivery, Shell handler discovery and authenticated Binder were verified on the
connected Android 14 phone. Version 0.1.4 adapts the existing Quickstep recents request,
instead of starting a competing transition. Scripted HOME/cancel/overview cycles and
request adaptation were verified against Android 14 WMShell in an emulator harness;
real finger/Quickstep arbitration and Trebuchet-equivalent behavior remain unverified.
This is not a validated Quickstep replacement.
After updating the hook APK, restart SystemUI or reboot to load the new code.

## Interface

The home screen uses the user's Android wallpaper, including live wallpapers,
and preserves platform icon masks, aspect ratios and work-profile badges.
The workspace spans the screen width; row count and cell height follow available
space above the dock. Horizontal swipes move pages with the finger and can interrupt
or reverse a settling spring. There is no launcher title/header on the desktop.
Long-press empty space, the search pill or the dock for settings.
Widgets occupy a separate scrollable page; icon pages do not scroll vertically.
A translucent four-icon dock, light app library, folder previews and grouped
settings follow iOS-inspired spacing. Panels use translucent fills, not live blur.
