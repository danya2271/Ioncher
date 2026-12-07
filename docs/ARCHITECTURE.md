# Architecture and boundaries

Current revision: 0.1.16-dev, protocol 12. Normal HOME does not depend on root.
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
requires no running, started or restarting original TouchInteractionService plus a
bounded, complete InputDispatcher inventory with no competing swipe-up/overview channels before creating ProviderInput.
Dormant service records with no process, start request or pending restart do not alone
block handoff; missing or saturated service inventories refuse ownership. The input
inventory proof remains mandatory. No input channel is destroyed to make room. Loss of eligibility pauses input, closes
history, drains Shell, disposes owned channels and restores the original binding.
Unconfirmed cleanup blocks acquisition. The original provider remains a recovery dependency;
OEM fallback component discovery is not yet generalized.

The root watcher enables the framework overlay only after fresh active ownership and
disables it on loss. At boot it clears persisted selection before SystemUI reconnects.
Provider health dumps expose two booleans. ActivityManager authorizes these dumps before
calling Service.dump on the app thread; checking an incoming Binder caller there is
incorrect. Control operations still authenticate independently.

ProviderRecovery distinguishes retryable attach/initialization/heartbeat failures from
unconfirmed input cleanup. Retries back off from 500 ms to eight seconds and only run
after rollback completes. Unlock resets the retry delay, not the cleanup safety block.
Attach/heartbeat/initialize callbacks carry generations so stale work cannot roll back
a newer connection. BridgeClient releases a bound-but-disconnected launcher service
before retrying; USER_PRESENT rearms attempts after a long lock period.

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
The replacement passes seven bounded value/velocity channels from Shell's last applied
pose to the launcher. These override the launcher's possibly-ahead local clock. Visible
alpha is converted to the reveal clock once at adoption; the completion clock starts anew.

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

C++ computes analytic spring samples as triples of value/velocity/target. Opening uses
5.2 Hz and an explicit 380 ms bound to eliminate the invisible tail. Window closure is
capped at 260 ms. Gesture HOME uses CloseMotion with native distance/speed timing between
140 and 260 ms; a finite quadratic base plus endpoint-flat velocity correction preserves
useful momentum. Opposing speed is removed, per-channel speed is bounded by target distance,
and extent derivatives are limited to prevent inverted rectangles. These limits intentionally
supersede unconditional velocity carry, which produced long icon excursions. Alpha/depth/radius
share the clock; app opacity stays high until the final icon crossfade. Java supplies a
bounded math fallback when JNI is absent. Surface capabilities never enter the math core.

Completion callbacks for window groups are deferred directly onto the current Shell
looper instead of taking a second trip through the motion IPC worker. The returning icon
is prepared on a separate artwork worker; a copied parent capability is released after use
and late artwork is removed if the session ended. Icon artwork is capped at 1.12 times
target size and revealed near the icon rather than scaled to the window's large bounds.

HOME retreats to scale .88 and wallpaper wrappers enlarge to 1.085, both centered.
A fixed capped blur kernel uses the platform blur-region alpha with smoothstep depth;
ROMs without setBlurRegions use the radius path. Region arrays are reused, and reflection
is resolved at session creation. This removes radius changes on the preferred path;
it does not prove faster GPU execution on physical hardware. Content reveal is short,
while geometry and depth continue together on the bounded opening spring.

## Overview

ShellRecentsMotion now owns direct finger tracking and HOME on Shell's Choreographer.
Every ordered input sample still reaches gesture policy; rendering coalesces to the latest
sample. Native geometry uses reused buffers. App surfaces no longer depend on launcher
Binder frame replies, its Choreographer, or main-thread card creation.
Local Shell frames apply their transaction synchronously on that same looper without
copying the geometry arrays or posting a second Shell queue entry. Binder frames still
copy their inputs and coalesce through the Shell queue; caller-owned arrays are never
retained by the local fast path. SystemUI resolves corner methods/display geometry once
per session. The first applied transaction logs only
admission latency and ownership state, never handles. This timing is diagnostic, not proof
of physical performance.

Launcher bundles mark Shell-driven motion. RecentsAnimation renders panel state but cannot
submit app frames or finish the Shell session until an explicit recentsTakeover supplies
bounded task IDs and current poses. On RECENTS/CANCEL, Shell publishes its last pose then
stops writing; the launcher adopts it and settles to current card/fullscreen geometry. A
finished gesture invalidates pending main-thread setup so a blocked UI cannot show stale
cards after HOME. Ordinary launcher-side motion remains available for tests/fallback.
Early takeover is tagged with its session ID: completion of an older session cannot erase
the handoff pending for the next one. Velocity sampling resets at adoption.

A new eligible gesture using the same input lifetime can catch a still-running HOME return.
An atomic request stops its terminal frame, Shell rebases to the current pose, and the next
finger trajectory begins there. Completion/catch are mutually exclusive at the endpoint;
old acknowledgements are generation/once gated. Death, cancellation and timeout still
converge through the session's existing Shell restore/finish path.
Frame calculation/publication and a catch request share a lock, so catch cannot rebase
from a computed terminal pose before that pose's transaction has been submitted.

ISystemUiSession.resumeReturningApp admits only an exact component of one still-owned
front live task, primary user and current HOME-return session. The launcher supplies an
authenticated one-use ILaunchClaim. An atomic LaunchAttempt makes the ordinary deadline
and live resume mutually exclusive. Rejection unfreezes the HOME curve; a successful
claim reverses the current pose on Shell using native analytic springs. A second HOME
gesture can catch that reopening trajectory. Completion returns to the app only after
the fullscreen endpoint commit, with a bounded fallback. Cancellation can notify the
claim once to retry ordinary launch while HOME is foreground; a later launch generation
or another deliberate gesture supersedes it. Unknown/multi-task/different-component
cases retain the ordinary launch/recents-drain path.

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
