# Ioncher

Android 14–17 HOME launcher with a C++ motion core and an optional LSPosed SystemUI
adapter. Current development build: **0.1.41-dev, protocol 24, versionCode 43**.
Normal HOME works without root. Full Trebuchet parity and iOS-level physical frame
pacing are not established.

App opening uses the original fast spring, and an ordinary return uses quadratic
ease-out. Wallpaper zoom and blur have a separate quick-start, gradual-braking curve
that runs through the whole transition. Defaults: 1.40× on opening, 1.34× to 1× on a
fresh HOME return, 95% blur and 80% speed. An immediate HOME swipe still blends from the current window,
zoom and blur rather than restarting them. A tap on an app tile during that return brakes the live
motion, then reverses the same task or overlaps it with the next app. Static and live wallpaper use a Shell
layer or a cached compositor mirror; otherwise, Android limits the zoom range.
Fullscreen PiP-capable apps also follow the finger. Saved PiP parameters alone
no longer skip the normal HOME animation. Android keeps the final PiP decision;
overview and cancellation do not request it. The system PiP handoff is not yet seamless.

Tapping a recent-task card expands the live app from that card's on-screen bounds
and rounded corners, without an icon morph. The same transition works from HOME
history and an app-origin overview; the overview stays underneath until completion.
Unsupported window layouts retain Android's animation.

Hold a tile to see its actions. Without lifting your finger, move to dismiss the
menu and drag the icon to a highlighted cell. Hold at the edge to change pages.
Moving onto another icon swaps their cells. Release outside the grid to cancel.

As the default HOME, Ioncher shows a draggable preview for Android shortcut pin
requests. Drop it on the workspace or choose **Добавить автоматически**. You can
also drag a published shortcut from an app's menu or use **Закрепить ярлык…**.
Placement and shortcut actions work without root. With a compatible SystemUI
bridge, supported shortcut launches animate from and back to the exact pinned
tile, independently of other icons for that package. If Android still lists a
shortcut as pinned by Ioncher but its tile is missing, HOME restores it in a
free cell on the next workspace load. No new pin request is needed.

In launcher settings, **Анимации приложений** controls both zoom amounts, blur strength
and speed. Changes are saved and sent to SystemUI as you move a slider. The next
transition uses the new settings without a restart; an active transition keeps its
profile to avoid a jump. The animation does not poll settings or read disk per frame.
Existing preferences are preserved; **Сбросить** selects the new defaults.
See `docs/COMPATIBILITY.md` and `docs/VERIFICATION.md` for test scope.

## Components

* `launcher`: workspace, dock, folders, app library/search, Android icons, widget host
  and overview UI. Framework-private reflection stays outside this app.
* `native`: host-testable gesture decisions, geometry, analytic springs, quadratic
  closure, transition overlap, icon morph, backdrop envelope and legacy input ownership policy.
  Android handles never enter the math core.
* `bridge-api`: authenticated, bounded AIDL sessions and exactly-once transition leases.
* `systemui-hook`: legacy Xposed API 82 and modern libxposed API 101 variants,
  WMShell adapters, input channels, watchdogs and surface transactions.
* `quickstep-provider`: system-installed Quickstep service identity. It relays the
  versioned overview contract to an authenticated SystemUI-owned endpoint.
* `quickstep-overlay`: mutable framework overlay selecting Ioncher's recents component.
* `packaging/kernelsu`: payload mounting, APK updates and conditional overlay selection.

## Build

Requires JDK 17+, SDK 37, build-tools 36+, NDK 27.3.13750724, Android CMake 4.1.2,
host CMake/C++ compiler, Python 3 and ShellCheck. Set `ANDROID_HOME` or put `sdk.dir`
in untracked `local.properties`.

```sh
./build.sh
ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests
```

The script builds all APKs/AAR and test APKs, runs host C++ and JVM tests, Android lint,
installer tests and optional instrumentation, then verifies signers, alignment, ZIP
payloads and hashes. Outputs are saved in `dist/`; generated artifacts are not committed.
The native host tests need no Android SDK:

```sh
cmake -S native -B out/native -DCMAKE_BUILD_TYPE=Debug
cmake --build out/native --parallel
ctest --test-dir out/native --output-on-failure
```

## Install

For the configured provider install `dist/Ioncher-0.1.41-dev-kernelsu.zip`, then reboot.
The module mounts the provider under `/product/app` and its overlay under
`/product/overlay`; it installs launcher and legacy-hook updates after boot without
uninstalling app data. KernelSU Next without a mount metamodule uses a RAM bind mirror
that retains existing product entries. This mount path is experimental and needs OEM
and other-module coexistence testing.

Select Ioncher as default HOME, enable the bridge in LSPosed with
`com.android.systemui` scope and enable **Собственный Quickstep** in Ioncher settings.
The provider setting defaults off. It requires portrait, primary user/display,
gestural navigation, an unlocked device and a connected animation client. SystemUI
first redirects the Quickstep binding, verifies the old input channels are gone and
then creates its own channels. The root watcher enables the config overlay only while
the provider reports fresh active ownership. Loss of eligibility drains Shell and
restores the original binding.
Temporary initialization/heartbeat failures retry after confirmed input restoration,
with backoff up to eight seconds. Unlock rearms the connection attempt. A failed input
cleanup still blocks acquisition; reconnect never bypasses disposal proof.

Without the system provider, install `dist/launcher.apk` and `dist/systemui-hook.apk`.
The legacy relay also needs `com.android.launcher3` scope. The ZIP does not install
LSPosed or an injection runtime, and does not configure their scopes.
`systemui-hook.apk` uses Xposed API 82 for compatible runtimes such as LSPosed 1.9.2;
`systemui-hook-modern.apk` requires libxposed API 101+. Install one hook variant.
Zygisk release numbers are a different version namespace.

Protocol 24 rejects incompatible companion protocol versions. Update launcher, hook and module together,
then reboot to reload injected code and system payloads. To recover, disable the
Ioncher module and/or LSPosed hook, reboot and select the previous HOME. Installed
launcher/hook updates remain until explicitly uninstalled.

## Motion and overview

Opening uses a 5.2 Hz critically damped spring and ordinary closing uses quadratic
ease-out. At 100% speed, they reach the exact endpoint at 380 ms and 260 ms.
For a live reversal, a 64 ms blend joins the new trajectory without extending
settlement. Compatible Shell transitions transfer the last pose and the shared
backdrop to one writer at a time, retaining completion/watchdog recovery. HOME
retreats by up to 12%. Blur regions keep a fixed, capped radius and vary opacity,
with a radius fallback where the region API is absent. Physical frame pacing still
needs measurement.
HOME gesture motion now runs on Shell's Choreographer in SystemUI, using the C++ math
backend. Input no longer makes a SystemUI -> launcher -> SystemUI round trip before the
window can follow the finger. Launcher UI prepares in parallel and cannot submit competing
frames. Recents/CANCEL receive an explicit numeric-pose handoff to the launcher animator.
At 100% speed, gesture closing uses the velocity-corrected quadratic path
over **140–260 ms**, selected from remaining travel and speed. Opposing/excessive momentum
is limited so a returning icon cannot fly away from its target. A second eligible swipe
can catch a HOME return before its endpoint. Completion still waits for a compositor
acknowledgement, with a recovery timeout. Icon artwork is prepared off Shell and appears
near the target at a bounded icon size instead of becoming a large flying square.

A tap on the same returning live task can reverse its HOME curve directly on Shell,
without waiting for closure or issuing a second LauncherApps launch. A one-use claim
excludes the ordinary launch deadline; rejected claims resume the original HOME curve.
The reopening task accepts another eligible HOME swipe. This path currently requires one
live task and an exact front-task component match. Launching a different app still drains
the old recents controller; it is not a fully concurrent recents-to-other-app handoff.
Merged window animators now receive the last Shell-applied numeric pose rather than
starting from a launcher frame which may not yet have reached the compositor.

An in-flight launch interrupted by a HOME gesture transfers the latest Shell-applied
bounds, estimated velocity, alpha, corners and depth into the recents controller. The
outgoing final transaction retains that pose instead of displaying the fullscreen launch
endpoint. A validated `TransitionUtil.newTarget` adapter seeds the incoming transaction;
unknown contracts retain the platform endpoint/recovery path. HOME settlement uses the
bounded native velocity-corrected curve. This path has A14 emulator regression and
SystemUI contract/transaction coverage; physical LSPosed pacing remains unverified.

Overview uses the same settled task catalogue and controls whether entered from
HOME or a supported app gesture. The HOME entry scales and raises the cards.
App entry settles the live window to the card bounds before blending into its
snapshot or placeholder. Wallpaper returns to its resting scale in step with
that movement, not during the snapshot crossfade. Shell's blur stays until the
overview window has drawn. After the final surface commit, the same panel and
window are adopted by HOME history. Swiping up on a card or tapping its close button removes
the task; remaining cards animate from their presented positions.

Overview uses an overlapping stack: older cards sit to the left, retreat in scale,
and move under the centered card. Pull right to browse older tasks. The stack uses
velocity-based snapping, edge resistance and immediate touch takeover during settlement.
Tapping empty space or performing HOME exits to the desktop. During HOME return the
panel passes touches through, and forwarded overview input is routed to the workspace. HOME history supports
swipe-up dismissal and bounded lazy thumbnails. Cached high-resolution platform snapshots
are scaled to card size (at most 2048px per edge / 2,097,152 pixels), transferred as
immutable shared-memory bitmaps and retained in a 32 MiB LRU cache. Android can still
supply a small or missing snapshot; no new capture or protected-buffer access is requested. Live window coordinates follow the
same pager geometry, including during entry. Selection expands only the chosen task. New HOME icon launches drain any remaining
recents controller on Shell's queue before admission. Launch IPC and LauncherApps run
on dedicated executors, separate from app/icon loading.

Only Shell's live targets receive surface motion while entering overview. The
settled catalogue is ordinary HOME history; it does not hold the Shell controller
open for browsing. Interactive two-live-window horizontal quick switch remains
outstanding.
Several assistant/taskbar/display callbacks in the configured endpoint are placeholders;
this is not yet a complete stock launcher replacement. Android 15–17/OEM runtime and
physical smoothness of this revision remain unverified.

See [compatibility](docs/COMPATIBILITY.md), [architecture](docs/ARCHITECTURE.md),
[verification](docs/VERIFICATION.md) and [device testing](docs/DEVICE_TESTING.md).
