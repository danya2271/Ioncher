# Ioncher

Android 14 / 15 / 16 / 17 launcher with a native animation core and an optional
LSPosed SystemUI adapter. **Early development, not a finished Quickstep replacement.**

## Design

* `launcher`: Kotlin HOME app, LauncherApps, native Android widget hosting,
  accessible platform icons, Android wallpaper and Choreographer-driven motion.
* `native`: host-testable C++ springs, gesture-decision state and batched
  window/recents frame geometry and single-owner Quickstep handoff policy behind JNI. It consumes samples supplied by the
  selected navigation provider; it does not capture system input, register as
  Quickstep, own Android surfaces or complete Shell transitions. Kotlin/Java
  adapters keep Android lifecycle and Binder responsibilities.
* `bridge-api`: versioned AIDL boundary. SystemUI owns transition completion.
* `systemui-hook`: separate legacy Xposed API 82 (including LSPosed 1.9.2) and
  modern libxposed API 101 builds, DexKit discovery, SystemUI + configured
  Launcher3 Quickstep scope, icon-bound window transitions and a switchable interactive
  recents path with Binder surfaces, cancellation and watchdog. No system_server hooks or SELinux edits.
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

The executable script builds both bridge variants, launcher APK, test APKs and bridge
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
SystemUI Bridge with scope `com.android.systemui` **and** `com.android.launcher3`,
then restart/reboot. The second scope supplies the default relay and verifies stock input teardown for the opt-in standalone provider.
For a modern API 101+ runtime, `dist/systemui-hook-modern.apk` is available separately.
Both bridge variants share a package ID and signer: install only one at a time.
Zygisk release numbers and Xposed API levels are separate; Zygisk alone is not an
Xposed framework. The launcher also works without the bridge.
Version **0.1.11-dev / protocol 8** requires updating both APKs together, then
rebooting to reload SystemUI and Launcher3. The legacy APK uses Xposed API 82;
Zygisk 1.9.2 is a different version namespace from libxposed API 101.

With an authenticated bridge and Ioncher selected as HOME, supported fullscreen
launches use a short-lived icon-geometry ticket before LauncherApps starts the app.
SystemUI owns the transition, a disposable animation layer and exactly-once completion.
A dedicated animation looper drives the window with a finite Bézier curve starting
at rest (420 ms opening/closing), without waiting on ViewRoot rendering. Alias/reused-task
matching checks the launched package and user. Unknown transitions stay with Shell.

«Системные жесты и недавние» uses the new `interactive_recents_v5` setting, enabled
by default in this revision and switchable in settings. The adapter requests admission
only after an upward direction lock. Horizontal quick switch stays with stock
Quickstep through its supported deferred-start consumer; no second input monitor is
created. Missing client, unsupported layout, keyguard or rejected admission preserves
stock handling. The surface endpoint is restricted to SystemUI; the input-only endpoint
authenticates the configured privileged Launcher3 UID.

The separate **«Собственный Quickstep»** setting requests SystemUI-owned gesture and
recents input channels. It defaults off. A C++ ownership policy requires authenticated
stock teardown before creating Ioncher's monitor; rollback drains Shell and disposes
Ioncher before restoring stock. The stock service stays bound for other system callbacks.
This is still experimental: primary user/display, portrait and fullscreen applications.
Version 0.1.11 adds a separate HOME overview with up to 32 eligible tasks, lazy
platform-sanitized thumbnails, task launch and dismissal. It does not park a Shell
transition. Open it with a bottom-edge swipe on HOME or the settings overview command
while the provider is active. Horizontal quick switch has a native direction/release
decision and preserves task order briefly for reversal, but uses the normal platform
task-open transition; interactive movement of two live windows is not implemented.
App-origin live recents and the HOME task-history panel are not yet one continuous flow.
The live A14 emulator channel handoff/restore is tested; actual LSPosed gestures and
Android 15–17/OEM runtime behavior remain unverified.

Android 14 emulator tests and scripted real-Shell sessions are recorded in
[verification](docs/VERIFICATION.md). Actual LSPosed finger gestures, physical frame
times, full recent-task history, dismissal and OEM compatibility still need device
validation. Normal HOME remains available without a root bridge.

## Interface

The home screen uses the user's Android wallpaper, including live wallpapers,
and preserves platform icon masks, aspect ratios and work-profile badges.
Long-press a library icon, drag to the workspace, and release over a cell. Holding
near an edge changes page, including a temporary empty page. Placement is persisted
without duplicate icons; dropping outside the grid cancels the operation.
The workspace spans the screen width; row count and cell height follow available
space above the dock. Horizontal swipes move pages with the finger and can interrupt
or reverse a settling spring. There is no launcher title/header on the desktop.
Long-press empty space, the search pill or the dock for settings.
Widgets occupy a separate scrollable page; icon pages do not scroll vertically.
A translucent four-icon dock, light app library, folder previews and grouped
settings follow iOS-inspired spacing. Only page position changes Android wallpaper offsets; app launch never pans the wallpaper.
Window frames, HOME depth, corners, wallpaper parents, blur and buffered return artwork
are applied by SystemUI. Launch blur covers HOME even if Shell supplies no wallpaper
target. Without a disposable wallpaper target, SystemUI requests platform wallpaper
zoom on a worker using its own window token. Recents surface motion uses a separate
Choreographer looper; the panel samples layout/input on main. One compositor commit
ends the window animation; an occluded launcher ViewRoot cannot delay it. Some wallpapers ignore offsets and some
devices disable compositor blur; no replacement wallpaper is generated.

The JNI core calculates opening/closing frames, batched recents bounds/alpha/radius,
aspect-preserving cover poses, finger-following cards, easing and gesture decisions.
The SystemUI/Quickstep hook APK and launcher package each include the native library.
Host CTest and Android instrumentation compare native results against Java fallback;
linkage failure falls back to bounded Java calculations. This reduces Kotlin math and
per-frame temporary geometry objects, but does not move View drawing, Binder,
SurfaceControl transactions or compositor work to C++, and does not register Ioncher
as the OS configured Quickstep package. The opt-in SystemUI provider takes input ownership
only after the stock service verifies channel teardown; that service remains bound for
other callbacks. The default mode continues to use the stock Quickstep relay.

Window return crossfades live content into the real app artwork. Recents uses a common
aspect-preserving card geometry before/after layout, cached icon destinations from
SystemUI, fixed release destinations and velocity-aware settlement after release. Finger-controlled travel is
separate from the finite settlement curve. Physical Vivo/OnePlus/iOS parity is not claimed.
