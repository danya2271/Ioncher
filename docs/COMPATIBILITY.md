# Compatibility and Trebuchet feature tracking

Updated: 2026-12-02. Version 0.1.5-dev: minimum SDK 34, target/compile SDK 37.

| Target | Build target | Physical device | System swipe-to-home |
|---|---|---|---|
| Android 14 / API 34 | minimum supported | NE2213 legacy adapter failed input arbitration; 0.1.5 emulator tests | input relay and Shell HOME tested with scripted real-UID events; new physical swipe unverified |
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
other Quickstep layouts, landscape/secondary displays, quick switch and trackpads are
not supported by the new relay. Unknown contracts leave stock handling enabled.
Autonomous HOME interception is disabled. The opt-in `interactive_recents_v4` setting
uses protocol 4 and is off by default, ignoring earlier broken experiment flags.
Physical Android 14 testing of 0.1.4 and the initial 0.1.5 monitor-based attempt
FAILED: InputDispatcher showed `[Gesture Monitor] swipe-up` cancelling Ioncher's
competing input monitor before its MOVE/UP delivery. A published target consequently
ended with input-cancel or the watchdog. Successful stock HOME returns were not credited.
The replacement uses Quickstep's own input consumer/monitor. SystemUI authenticates
its UID and arms completion, Binder death and a timeout before admission. No stock
Recents request is launched for an admitted DOWN; SystemUI starts the single Shell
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
| Full-width swipe pages, dock, folders | yes; adaptive 2–6 rows | drag/reorder, folder renaming |
| Adaptive/badged icons | yes | icon packs, themed icons |
| Widget picker / binding / configuration | yes | resize handles, drag layout |
| Work profiles | LauncherApps enumeration | profile pause/resume UI |
| Long-press app shortcuts / app info | yes | pinned shortcuts |
| Hidden apps, grid settings | yes | migration/backup |
| Accessibility | native views/labels | TalkBack/device QA |
| Notification dots | no | user-approved notification listener |
| Custom recents / quick switch | experimental live-target cards | full history, dismissal, complete device validation |
| Interactive home gesture | experimental opt-in adapter | single-monitor relay implemented; physical LSPosed input unverified |
| Predictive back | platform default | custom back integration |
| Private Space | no | dedicated SDK 35+ locked-profile UX |

Never treat an Android version number as a sufficient compatibility fingerprint.
Hook discovery cache must include ROM build and APK identity and validate signatures
again on each process start. No ambiguous DexKit candidates are accepted.
