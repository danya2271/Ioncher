# Compatibility and Trebuchet feature tracking

Updated: 2026-12-02. Minimum SDK 35, target/compile SDK 37.

| Target | Build target | Physical device | System swipe-to-home |
|---|---|---|---|
| Android 15 / API 35 | minimum supported | not tested | not implemented |
| Android 16 / API 36 | supported SDK range | emulator tested; no physical device | not implemented |
| Android 17 / API 37 | compile target | not tested | not implemented |
| HyperOS / ColorOS / other OEM | no guarantee | not tested | no OEM bypass |

Modern libxposed **API 101+** is required. Legacy API 93/100-only frameworks
cannot load this module. KernelSU requires a compatible Zygisk implementation
and LSPosed separately; installing a KernelSU ZIP alone does not inject hooks.
An optional experimental non-interactive HOME-to-icon transition exists. It is off
by default and has not been validated with LSPosed. It is not global gesture support.

## Launcher feature checklist

This is a functional foundation, not full Trebuchet parity.

| Feature | Planned first revision | Outstanding |
|---|---|---|
| HOME role / app launching | yes | device validation |
| App drawer / local search | yes | indexing shortcuts |
| Launcher-local upward library swipe | yes | first swipe immediately after cold launch can be lost |
| Persistent pages, dock, folders | yes | drag/reorder, folder renaming |
| Adaptive/badged icons | yes | icon packs, themed icons |
| Widget picker / binding / configuration | yes | resize handles, drag layout |
| Work profiles | LauncherApps enumeration | profile pause/resume UI |
| Long-press app shortcuts / app info | yes | pinned shortcuts |
| Hidden apps, grid settings | yes | migration/backup |
| Accessibility | native views/labels | TalkBack/device QA |
| Notification dots | no | user-approved notification listener |
| Custom recents / quick switch | no | authenticated interactive gesture adapter |
| Predictive back / home gestures | platform default | WMShell/Quickstep integration |
| Private Space | no | dedicated SDK 35+ locked-profile UX |

Never treat an Android version number as a sufficient compatibility fingerprint.
Hook discovery cache must include ROM build and APK identity and validate signatures
again on each process start. No ambiguous DexKit candidates are accepted.
