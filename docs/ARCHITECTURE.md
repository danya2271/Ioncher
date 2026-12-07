# Architecture and boundaries

Current revision: 0.1.13-dev, protocol 10. Normal HOME does not depend on root.
No system_server hook, TransitionPlayer replacement, SELinux-policy change,
SurfaceFlinger patch or CPU/GPU scheduler modification is included.

## Configured Quickstep

KernelSU mounts a system `dev.ioncher.quickstep` package and a mutable framework
configuration overlay. The provider exposes a STATUS_BAR_SERVICE-protected Quickstep
service and an independently authenticated control Binder. Only the platform-signed
SystemUI UID can attach an endpoint, detach or send ownership heartbeats; provider and
hook signing certificates must match. Endpoint capabilities remain process-local.

SystemUI uses versioned generated AIDL contracts: API 34 IOverviewProxy, API 35
IOverviewProxy with long state flags, and API 36+ ILauncherProxy with display IDs.
API 37 currently uses the API 36 candidate and has no runtime validation. The provider
relays bounded oneway transactions, preserving Binder handles. The SystemUI adapter
validates its provider caller again. Overview commands are implemented; many assistant,
taskbar and display callbacks authenticate but are placeholders.

ConfiguredQuickstep validates HOME, user/display/orientation, navigation mode, keyguard,
Shell readiness and the live client before redirecting the OS Quickstep binding. It
requires original TouchInteractionService shutdown plus a bounded, complete InputDispatcher
inventory with no competing swipe-up/overview channels before creating ProviderInput.
No input channel is destroyed to make room. Loss of eligibility pauses input, closes
history, drains Shell, disposes owned channels and restores the original binding.
Unconfirmed cleanup blocks acquisition. The original provider remains a recovery dependency;
OEM fallback component discovery is not yet generalized.

The root watcher enables the framework overlay only after fresh active ownership and
disables it on loss. At boot it clears persisted selection before SystemUI reconnects.
Provider health dumps expose two booleans. ActivityManager authorizes these dumps before
calling Service.dump on the app thread; checking an incoming Binder caller there is
incorrect. Control operations still authenticate independently.

Without the system provider the existing Launcher3 relay/StockInputLease path remains.
It requires Launcher3 scope and verified teardown; the native ownership policy governs
that path. The configured provider uses its own checked Android lifecycle.

## Window animation

The launcher sends bounded visible icon targets and a one-use launch ticket before
LauncherApps launches. SystemUI admits only supported primary-display, same-user,
fullscreen app/HOME transitions. Rotation, keyguard, unknown independent windows,
unsupported flags and missing client retain stock handling.

Each admitted transition gets a temporary wrapper, buffered icon artwork, a lease,
client-death handling and a watchdog before surfaces are mutated. A worker Choreographer
in the launcher drives independent task states; SystemUI applies app geometry, corners,
HOME scale, wallpaper depth and blur together on Shell's executor. Handles never enter
the native math core or logs. SurfaceControl commit acknowledgements normally gate
completion, with a bounded fallback for recovery.

Compatible merge requests enter a group of at most eight members. Child merges are
acknowledged immediately so WMShell can accept subsequent requests; the playing root
finishes only after all group members are visually complete. Normal merge consumption
is distinguished from abortion. The barrier is idempotent and cancellation converges
all members before cleanup. Completed merged children can retire while the playing
root remains; a checked `Transitions.onMerged` contract captures the child's actual finish
transaction even when the child has no request handler. Unknown merge lifecycle disables
owned merges. Visual completion removes that member's watchdog immediately. Unknown merges stop owned animations and return to Shell.
A same-task replacement transfers the current pose; another task can continue closing
while the newly launched task opens. Shared HOME/wallpaper/blur ownership transfers to
the latest transition. This path needs real-device merge and compositor validation.

When a gesture interrupts launch, the old owner stops accepting frames on Shell's
executor. A bounded `GestureHandoff` copies each eligible task's latest applied pose and
estimates velocity from the last two transaction samples. The final merged transaction
appends that geometry after platform resets, then the old group finishes exactly once.
No animation clock is fast-forwarded to fullscreen. The recents `newTarget` hook resets
the original child transform and applies the inherited pose to Shell's disposable parent
before its start transaction is applied. Target adoption additionally matches surface
identity; capabilities remain process-local and are released after adoption or recovery.
The launcher receives only bounded numeric motion channels alongside its normal targets.

Recents carries inherited geometry into finger tracking and uses a separate finger-progress
value on layout updates (depth is not finger travel). Native quadratic settlement carries
incoming speed into HOME, with a lower bound on shrinking width/height to prevent inverted
frames. The SystemUI HOME wrapper owns live-recents depth; the View tree does not apply
that scale a second time. Missing pose contracts retain ordinary Shell endpoint recovery.
This is not a guarantee of seamless behavior on every optimized/OEM Shell implementation.

C++ computes analytic spring samples as triples of value/velocity/target. Retargeting
preserves both value and speed. Closing uses a finite quadratic ease-out trajectory,
`1 - (1-t)^2`, over 340 ms. Reversals add an endpoint-flat momentum correction to match
the incoming speed. Alpha/depth/radius share the clock. Kotlin retains frame scheduling,
Binder and surface ownership. Java math provides bounded fallback if JNI is missing.

HOME retreats to scale .88 and wallpaper wrappers enlarge to 1.085, both centered.
A fixed capped blur kernel uses the platform blur-region alpha with smoothstep depth;
ROMs without setBlurRegions use the radius path. Region arrays are reused, and reflection
is resolved at session creation. This removes radius changes on the preferred path;
it does not prove faster GPU execution on physical hardware. Content reveal is short,
while geometry and depth continue together on a 4.1 Hz opening spring.

## Overview

RecentsAnimation runs surface frames independently from the main ViewRoot. It coalesces
gesture samples, snapshots card geometry on main and publishes UI depth without a FIFO
backlog. The current presented pose and visual channels carry across destination changes.
A single pager position drives both card Views and live surface bounds. Overview can be
scrolled during entry; scrolling translates settlement geometry rather than waiting for
the entry animation to finish. Nonprimary windows are offset to their actual card positions.

RecentsPanel places older cards to the left in an overlapping stack with shared
position/scale geometry for Views, live windows and hit testing. Pulling right advances
to older tasks. Live Shell parents are relayered by proximity to center. Axis locking,
velocity-based snap, rubber-banded ends and immediate touch takeover remain. HOME history supports upward dismissal,
accessible close buttons, separate per-card exit animations and three lazy visible
thumbnails. Offscreen translations are bounded by the surface protocol.

An empty-background tap or HOME gesture settles overview to HOME. The system input
monitor accepts HOME gestures while either overview is visible. The panel becomes
non-intercepting during HOME return; consumer events are allowed during that destination
and forwarded to the workspace. A new authenticated icon-launch ticket requests recents
finish and waits at most 90 ms on the Binder thread for Shell cleanup/admission release.
No UI/Shell looper waits on the latch. The launcher has separate bounded-lifetime worker
queues for launch IPC, LauncherApps and catalogue/icon loading; its 120 ms admission
deadline remains a recovery path, not a guarantee of animation ownership.

Live Shell recents currently exposes live targets with a 15-second watchdog. HOME history
is a separate 32-task catalogue session with a two-minute bound, lazy sanitized thumbnails
and task actions. Snapshot retrieval requests the cached high-resolution image without
capture, rejects protected/unbounded buffers, scales to visible card size and sends an
immutable shared-memory bitmap (2048px edge / 2,097,152 pixel / 8 MiB limits). The UI
holds a 32 MiB LRU and binds images only for the three visible cards. Motion IPC and
snapshot loading use separate workers; per-frame identity checks compare the cached,
previously authenticated package UID. Selection from HOME history still uses a platform task-open transition;
there is no unified app-origin history yet. Horizontal quick switch uses a native decision
and platform transition, not two simultaneously finger-controlled live tasks.

## Launcher and tests

Android draws the selected wallpaper and native accessible Views/widgets. C++ supplies
motion and gesture calculations; this is not a Vulkan-rendered desktop. Framework-private
reflection remains inside systemui-hook. HOME role, app library/search, folders, dock,
widget binding, workspace placement and library-to-home drag work without the root bridge.

Host C++ tests do not need an SDK. JVM tests cover geometry, rapid retargets, quadratic
closure, paging and group completion. Instrumentation verifies actual JNI parity,
card gestures, endpoint commits, independent animations, provider wire widths, health
dumps and caller rejection. These tests do not establish physical frame pacing,
Trebuchet parity or Android 15–17/OEM compatibility. See COMPATIBILITY.md and VERIFICATION.md.
