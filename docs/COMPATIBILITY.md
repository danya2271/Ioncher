# Compatibility and Trebuchet feature tracking

Updated: 2026-12-05. Version 0.1.9-dev: minimum SDK 34, target/compile SDK 37.

| Target | Build target | Physical device | System swipe-to-home |
|---|---|---|---|
| Android 14 / API 34 | minimum supported | NE2213 older monitor failed; 0.1.9 emulator tests | intermediate surface/blur/zoom and scripted recents relay tested; physical LSPosed gesture unverified |
| Android 15 / API 35 | supported SDK range | not tested | relay implemented; runtime unverified |
| Android 16 / API 36 | supported SDK range | earlier revision emulator tested; no physical device | relay implemented; current runtime unverified |
| Android 17 / API 37 | compile target | not tested | relay implemented; runtime unverified |
| HyperOS / ColorOS / other OEM | no guarantee | not tested | no OEM bypass |

## Standalone Quickstep feasibility

Selecting a third-party HOME does not select the SystemUI overview provider. AOSP
Android 14–17 resolve that separately from the package named by
`config_recentsComponentName`; their `OverviewProxyService` / `LauncherProxyService`
then resolves the `QUICKSTEP_SERVICE` action with `MATCH_SYSTEM_ONLY`. On Android 14,
`STATUS_BAR_SERVICE` is signature-only. Android 16/17 additionally recognize the
system-only `recents` permission flag. Installing an ordinary Ioncher APK under a
system-looking path is therefore not sufficient to make it a valid Quickstep service.
The resource may also be non-overlayable on a particular ROM, and Android 15–17 OEM
overlays have not been tested. Do not change the HOME default, overlay the framework
resource, disable Launcher3, or start a second input monitor as a workaround.

The current supported prototype continues to use the configured provider's own input
monitor and defers its stock gesture until admission; Launcher3 remains required for
interactive gestures. A standalone replacement needs a per-version system integration
that passes the service permission/resolution checks, negotiates each Overview Binder
contract and shell capability set, and waits for the old provider to dispose its input
monitor before enabling a new one. Until that integration and its rollback path have
passed device tests on each supported release, standalone-provider mode is unavailable.
An Android-independent C++ handoff policy now models those acknowledgements, ownership,
timeouts, stale generations and fail-closed rollback for host tests. It is not wired to
Android service binding or an input monitor and does not change provider ownership.
The Android 14 emulator's optimized SystemUI was also inspected: its recents controller
uses the reason-first `cancel(String, boolean, boolean)` order, while the source-order
contract is retained for other releases. A platform-signed isolated probe exercised the
live handler's exact-runner cancellation and repeated-cancel behavior. Unknown layouts
still disable this recovery path.

The native `ioncher` library contains deterministic C++ motion/gesture math and analytic
springs; native batched-frame/JNI parity is tested on the Android 14 x86_64 emulator.
The hook APK is built with its own copy of the library so its Quickstep input policy can
use native code in that process. The instrumented hook-APK JNI check and full workflow passed on Android 14
x86_64 (32 launcher and 19 hook tests). JNI linkage failures fall back to Java. This does **not** implement an Ioncher Quickstep provider, hook the Android
compositor, transfer surface ownership to C++, or move View drawing/Binder/SurfaceControl
transactions out of Android. Android 15–17, physical native-hook loading, OEM behavior,
and physical frame pacing remain unverified. Gesture capture still depends on LSPosed
injection into the configured Quickstep package and that provider's input monitor.

Two separate bridge APKs are built. The default `systemui-hook.apk` uses legacy
Xposed API 82 callbacks and metadata, suitable at the API level for LSPosed 1.9.2.
It contains no modern libxposed entry point/classes. The optional
`systemui-hook-modern.apk` requires modern libxposed **API 101+**. It contains no
legacy entry point. Both use the same SystemUI controller and package ID; choose
one APK, not both. Zygisk versions are not Xposed API levels. The runtime must
itself support the installed Android/ROM; a legacy adapter cannot fix an incompatible
LSPosed installation. Legacy injection was verified on the connected Android 14
phone (LineageOS 21); modern injection remains untested.
KernelSU requires a compatible injection runtime and LSPosed separately; installing
the KernelSU ZIP alone does not inject hooks. The ZIP installs the legacy APK.
Scope is now SystemUI **and** `com.android.launcher3`; existing LSPosed installations
must add the second package and restart both processes. The configured recents package
must be a system app with MONITOR_INPUT. It need not share the `android` platform
certificate: AOSP Launcher3 uses its own system certificate. OEM recents packages,
other Quickstep layouts, landscape/secondary displays and trackpads are
not supported by the new relay. Horizontal quick switch is left to stock after direction
lock; both directions are covered by hook-fixture tests, not physical gesture QA. Unknown contracts leave stock handling enabled.
Protocol 6 is incompatible with protocols 4/5; update both APKs and reload injected processes.
The new `interactive_recents_v5` setting defaults on, can be disabled, and ignores older
experiment flags. Ordinary HOME remains functional without the bridge. The default Shell
adapter now owns eligible icon launch/return transitions with bounded tickets, selected-HOME
validation, death/timeout recovery and merge/consume cleanup. It excludes unsupported flags,
keyguard, multiwindow/rotation and cross-user launches. Android 15–17 runtime is unverified.
Wallpaper parallax, compositor HOME depth, disposable wallpaper zoom and compositor blur
are implemented. ROMs which supply no distinct disposable wallpaper target receive platform
wallpaper zoom from a SystemUI-owned window token on its worker. This fallback is
asynchronous and may be restricted/ignored by a ROM or live wallpaper.
Visual quality, live wallpaper behavior, OEM blur availability and physical
frame times remain unverified; an emulator's blur-support property is not pixel validation.
Physical Android 14 testing of 0.1.4 and the initial 0.1.5 monitor-based attempt
FAILED: InputDispatcher showed `[Gesture Monitor] swipe-up` cancelling Ioncher's
competing input monitor before its MOVE/UP delivery. A published target consequently
ended with input-cancel or the watchdog. Successful stock HOME returns were not credited.
The replacement uses Quickstep's own input consumer/monitor. SystemUI authenticates
its UID and arms completion, Binder death and a timeout before admission. Stock sees DOWN in deferred mode; horizontal input stays stock. No stock
Recents request is launched for an admitted vertical stream; SystemUI starts the single Shell
session. The original Quickstep implementation handles gestures refused at admission.
The new relay is tested with scripted input from the actual Launcher3 UID and real
Android 14 Shell; it has not been injected via LSPosed on the user's phone. Method-signature
validation of input/cleanup methods succeeded on the AOSP14 emulator. SystemUI's
surface endpoint remains protected separately. Live overview sessions currently expire
after 15 seconds and return to the app; permanent overview/task-history support remains
outstanding. See VERIFICATION.md for exact checks.
Android 14 app enumeration skips the SDK 35-only LauncherUserInfo/Private Space API.
Its SystemUI adapter recognizes the inherited default `onTransitionConsumed` callback,
as well as the five-argument `mergeAnimation` contract. Rooted-device validation
is still required; unknown framework layouts leave stock behavior untouched.

## Launcher feature checklist

This is a functional foundation, not full Trebuchet parity.

| Feature | Planned first revision | Outstanding |
|---|---|---|
| HOME role / app launching | yes | broader OEM validation |
| App drawer / local search | yes | indexing shortcuts |
| Launcher-local upward library swipe | yes; 1:1 travel, slop/cancel regression tests | cold-launch input timing still needs hardware QA |
| Full-width pages, dock, folders | library long-press drag/drop with saved cell and edge paging; adaptive rows | general desktop reorder, folder renaming |
| Adaptive/badged icons | yes | icon packs, themed icons |
| Widget picker / binding / configuration | yes | resize handles, drag layout |
| Work profiles | LauncherApps enumeration | profile pause/resume UI |
| Long-press app shortcuts / app info | yes | pinned shortcuts |
| Hidden apps, grid settings | yes | migration/backup |
| Accessibility | native views/labels | TalkBack/device QA |
| Notification dots | no | user-approved notification listener |
| Custom recents / quick switch | experimental live-target cards | full history, dismissal, complete device validation |
| Interactive home gesture | experimental switchable adapter | single-monitor relay implemented; physical LSPosed input unverified |
| Predictive back | platform default | custom back integration |
| Private Space | no | dedicated SDK 35+ locked-profile UX |

Never treat an Android version number as a sufficient compatibility fingerprint.
Hook discovery cache must include ROM build and APK identity and validate signatures
again on each process start. No ambiguous DexKit candidates are accepted.

## 0.1.9 backdrop and recents corrections

User testing rejected the 0.1.8 result: launch wallpaper/blur disappeared and return/overview
remained rough. Completion callbacks in that revision did not prove visual quality.
The 0.1.9 launch blur layer is unconditional and sits above HOME; platform zoom is restored
when Shell omits wallpaper targets. Recents surface motion has a separate frame looper,
cached UI geometry, coalesced panel updates, and no PackageManager query on gesture start.
Finger tracking follows upward displacement. Stopped releases start from rest, window
launch/return uses the full 420ms curve, and icon artwork starts its crossfade earlier.
Return admission accepts a dock icon outside an inset application content rectangle.

Android 14 emulator compositor samples show launch blur increasing from 10 to 58px,
HOME scales 1.00 -> .93 and wallpaper scales 2.06 -> 1.89. Scripted HOME returned through
16 distinct sampled app positions; blur changed 0..39px and icon opacity included
.003/.390/.835, with the 192x192 icon buffer present. HOME/CANCEL/overview HOME/selected
app completed with fallback=false and no remaining Ioncher layers. These dumps confirm
intermediate state, not physical frame pacing or pixel quality. No phone is connected.
Android 15–17, physical LSPosed gesture arbitration, live wallpaper/OEM blur and thermal
120Hz behavior remain unverified. Full task history/dismissal remains outstanding.

## Earlier 0.1.8 synchronized transition revision

SystemUI applies window transforms, HOME depth, corners, wallpaper parents, blur and
buffered return artwork in one transaction. Finishing waits for its commit callback.
A hidden HOME ViewRoot no longer gates completion or supplies the moving icon. The
160ms fallback preserves recovery; logs distinguish fallback=true from normal completion.
Return targets preserve the actual launch icon within the current published workspace;
press-scale is reset before measuring. Recents destinations freeze on release and only
the selected task expands when leaving overview.

Android 14 x86_64 real-WMShell harness: opening ~455ms and closing ~413ms completed with
fallback=false, as did scripted HOME, CANCEL, overview -> HOME. The test handler registers
directly with Shell; this is not physical LSPosed input/visual QA. Android 15–17, alias
icon artwork, ROMs lacking buffer-layer contracts, live wallpapers and blur quality remain
unverified. Package artwork is used for the moving icon; activity-specific icons may differ.

## Earlier 0.1.7 motion and placement revision

App launches no longer add depth to wallpaper X/Y offsets. Wallpaper zoom is requested
from a window owned by SystemUI's own WindowSession, with private access confined to
the hook. Temporary wallpaper parents remain a fallback. The ROM/wallpaper can restrict
zoom/blur; compositor visual quality still needs physical tests.

Window opening/closing now runs on a separate Choreographer looper (420/380 ms) with an
emphasized Bézier curve. Recents finger travel remains input-controlled; release uses
a finite velocity-aware curve and zero terminal speed. Cards share pre-layout geometry
and aspect ratio. SystemUI includes cached icon bounds in recents bundles, so a hidden
HOME cannot make the target disappear. Return crossfades app content into icon artwork.

Library long-press drag/drop, the chosen cell, avoiding duplicates and persistence across
Activity recreation were exercised with real injected touch events on Android 14 x86_64.
The normal launcher and native spring still operate without a bridge. Drag/drop across
work-profile boundaries, multiwindow and OEM launchers remain unverified.
