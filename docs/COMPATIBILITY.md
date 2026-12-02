# Compatibility and Trebuchet feature tracking

Updated: 2026-12-02. Version 0.1.4-dev: minimum SDK 34, target/compile SDK 37.

| Target | Build target | Physical device | System swipe-to-home |
|---|---|---|---|
| Android 14 / API 34 | minimum supported | earlier NE2213 launcher/injection tests; 0.1.4 emulator tests | Shell HOME/cancel/overview and request adaptation verified in harness; physical swipe unverified |
| Android 15 / API 35 | supported SDK range | not tested | not implemented |
| Android 16 / API 36 | supported SDK range | earlier revision emulator tested; no physical device | not implemented |
| Android 17 / API 37 | compile target | not tested | not implemented |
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
An optional experimental non-interactive HOME-to-icon transition exists. It is off
by default. The separate interactive-recents setting uses a primary-display input
monitor and the existing WMShell recents handler. Handler capture, monitor registration,
event delivery and authenticated Binder were observed on the phone. Actual animation
publication and HOME/cancel/overview completion were subsequently exercised against
real Android 14 WMShell using an emulator instrumentation harness. An adopted request
with a Launcher3-created PendingIntent completed HOME; a request without a gesture
was left unchanged. The harness invokes the adapter directly, not through LSPosed,
and uses scripted progress, not real fingers. Task selection and physical input
arbitration remain unverified. Version 0.1.4 adopts Quickstep's existing recents
request instead of starting a second transition from the input monitor's MOVE.
Do not treat a stock swipe returning HOME as evidence of our adapter running.
The non-interactive HOME path is disabled when interactive recents is requested,
so the two adapters cannot independently animate the same HOME return.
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
| Interactive home gesture | experimental opt-in adapter | scripted Shell cycles verified; physical swipe/Quickstep arbitration unverified |
| Predictive back | platform default | custom back integration |
| Private Space | no | dedicated SDK 35+ locked-profile UX |

Never treat an Android version number as a sufficient compatibility fingerprint.
Hook discovery cache must include ROM build and APK identity and validate signatures
again on each process start. No ambiguous DexKit candidates are accepted.
