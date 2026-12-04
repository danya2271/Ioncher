# Compatibility and Trebuchet feature tracking

Updated: 2026-12-04. Version 0.1.7-dev: minimum SDK 34, target/compile SDK 37.

| Target | Build target | Physical device | System swipe-to-home |
|---|---|---|---|
| Android 14 / API 34 | minimum supported | NE2213 older monitor failed; 0.1.7 emulator tests | icon window transitions and scripted recents relay tested; physical LSPosed gesture unverified |
| Android 15 / API 35 | supported SDK range | not tested | relay implemented; runtime unverified |
| Android 16 / API 36 | supported SDK range | earlier revision emulator tested; no physical device | relay implemented; current runtime unverified |
| Android 17 / API 37 | compile target | not tested | relay implemented; runtime unverified |
| HyperOS / ColorOS / other OEM | no guarantee | not tested | no OEM bypass |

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
Protocol 5 is incompatible with protocol 4; update both APKs and reload injected processes.
The new `interactive_recents_v5` setting defaults on, can be disabled, and ignores older
experiment flags. Ordinary HOME remains functional without the bridge. The default Shell
adapter now owns eligible icon launch/return transitions with bounded tickets, selected-HOME
validation, death/timeout recovery and merge/consume cleanup. It excludes unsupported flags,
keyguard, multiwindow/rotation and cross-user launches. Android 15–17 runtime is unverified.
Wallpaper parallax, workspace RenderEffect, disposable wallpaper zoom and compositor blur
are implemented. Visual quality, live wallpaper behavior, OEM blur availability and physical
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

## 0.1.7 motion and placement revision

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
