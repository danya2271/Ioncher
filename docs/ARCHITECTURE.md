# Architecture and boundaries

## Why not blindly adopt the supplied design

WMShell handles many transitions, but the navigation gesture input consumer and
interactive recents animation normally involve the selected Quickstep provider.
Hooking `DefaultTransitionHandler.startAnimation` does **not** by itself implement
swipe-to-home or make a third-party app the overview provider.

DexKit finds bytecode candidates, not semantic compatibility. Android 14/15/16/17,
monthly releases and OEMs require signature validation and device testing.
SystemUI can also run Shell in different packaging/classloader arrangements.
Unknown layouts must leave the original handler untouched.

Public NDK surface APIs do not expose every WMShell operation. A future surface
driver must keep framework-private access inside the privileged adapter. Binder
can transfer SurfaceControl capabilities, but does not bypass caller permission
checks or all SELinux policy. Corner radius / background blur are not universally
available public operations.

## Current data path (0.1.9-dev, protocol 6)

1. The launcher is an ordinary HOME app and keeps working without root.
2. The module loads only in SystemUI and configured Launcher3. There are no
   system_server hooks, TransitionPlayer replacement, SELinux or scheduling edits.
3. An authenticated Binder session publishes bounded visible icon geometry and a
   one-use launch ticket (component, UserHandle, icon bounds, monotonic request time).
4. The UI never blocks on launch admission. LauncherApps starts after worker admission,
   with a 120 ms fallback deadline; a late ticket is cancelled. Normal public
   ActivityOptions/source bounds provide the bridge-absent path.
5. SystemUI resolves the selected HOME independently from the configured recents
   provider. App launch aliases are resolved, and a reused task may match the ticket's
   package/user while still reporting its old root activity. Tickets expire after
   1500 ms and cannot authorize another user's window.
6. Gesture input waits for direction lock. Horizontal/diagonal input remains stock;
   admitted upward input uses the existing Quickstep monitor and one Shell session.

## Native motion boundary

The host C++ core calculates validated gesture-policy state, Bézier/reveal/settlement
curves, aspect-preserving geometry and each recents frame for up to 32 tasks in one JNI
call. Kotlin supplies preallocated input/output buffers and retains Choreographer,
View/Panel updates, task metadata and Binder lifecycle. The legacy and modern hook APKs
also compile/package the same native library because the Quickstep hook runs in a
different process from HOME. Device tests explicitly require and compare JNI there and
in HOME. This is a math/data-path migration, not a native renderer: no View, SurfaceControl
transaction, SystemUI executor, transition ownership or completion path is moved into
the C++ library.

The platform's configured Quickstep service still creates the system input consumer and
monitor. Ioncher only hooks its input consumer after LSPosed scope is enabled for
`com.android.launcher3`; selecting Ioncher as HOME is not sufficient. Therefore the
current path is not independent of Trebuchet. Registering Ioncher as the OS Quickstep
provider requires a separate Android-version/OEM adapter for OverviewProxyService,
privileged service binding and Shell lifecycle. AOSP additionally resolves
`QUICKSTEP_SERVICE` with `MATCH_SYSTEM_ONLY`; Android 14 requires signature permission,
while Android 15–17 add the system-only `recents` permission flag. Replacing the intent
or HOME role alone cannot pass those checks. No standalone provider is implemented,
and the old monitor is never displaced
until an exact cleanup acknowledgement/verified teardown exists.

## Window transitions

The default-handler adapter is now installed. It only owns primary-display fullscreen
transitions between the selected Ioncher HOME task and one standard app. It tolerates
non-independent child changes and separately handles known wallpaper changes. Rotation,
multiple roots, unknown independent changes/flags, keyguard and multiwindow fail open.
Opening ownership additionally requires the launch ticket; closing needs a published
visible icon. This is deliberately narrower than all Android/OEM transitions.

The adapter validates merge/consume callbacks before enabling ownership and accepts
one- or two-argument Shell completion callbacks. Recovery (client death, watchdog and
exactly-once gate) is installed before mutating surfaces. SystemUI places a disposable
container under the transition root and sends only that wrapper to the authenticated
launcher. The start transaction already places an opening wrapper over the icon,
avoiding an initial fullscreen frame. A finite Bézier curve starting from rest drives uniform scale, position, centered crop and alpha from
icon to window or back. A dedicated launcher HandlerThread owns Choreographer and sends
bounded frame geometry to SystemUI. The Shell executor applies window crop/position,
HOME scale/opacity, buffered icon artwork, corners and available wallpaper transforms
in a single transaction. Opening continues after onPause. LauncherApps start runs on a
worker; no per-frame Window attribute relayout or redundant IME close runs on the UI looper.

The terminal frame includes an authenticated IFrameCommit callback. Normal completion
waits for SurfaceControl.Transaction's commit listener, not a timer or hidden HOME frame.
Commit is submission by the compositor, not proof of physical display presentation.
The returning icon is a session-local 192px transparent buffer above the app; a blocked
HOME ViewRoot cannot drop it. The package artwork may differ for activity aliases/icon
packs; app-specific alias artwork is not yet supplied by the launcher. It never persists
or logs surface handles. After the commit Shell removes all temporary layers together.

Corner, wallpaper-parent transforms and effect-layer blur use private reflection only
inside the hook. Frame requests are coalesced on the Shell executor. Wallpaper parents
and blur layers are disposable. Cleanup is prepended to Shell's final transaction so
Android's final reparent/visibility wins; the adapter does not apply or close that
Shell transaction. Consumed transitions restore before the callback can release surfaces
and do not call Shell completion twice. The client has a 750 ms recovery timer, a
160 ms terminal commit fallback, and
SystemUI a 900 ms watchdog; logs distinguish FINISHED, TIMEOUT and CLIENT_DIED.

Recents freezes actual presented geometry and destination at finger-up. Layout changes
cannot retarget an in-flight settle. Only the selected card expands on task selection;
other live targets fade. Settled overview scrolling still repositions its live cards.
Recents applies window geometry, corners, wallpaper/blur and returning artwork in one
SystemUI transaction, with the same terminal commit callback and bounded fallback.
The overview View hierarchy remains on the unscaled HOME surface so card input geometry
and title positions agree with the surface coordinates.

In 0.1.9 recents geometry and settlement use their own HandlerThread/Choreographer.
Main snapshots card coordinates at publication and scroll/layout, then coalesces panel
progress; compositor blur is not duplicated by a workspace RenderEffect. It does no per-frame synchronous animation IPC.
Early gesture samples survive asynchronous preparation. A generation guards both
queued layout and cleanup against a replacement session. Finger travel anchors the
window bottom to upward input displacement; resting releases use zero initial velocity.

Launch backdrop blur is a sibling above HOME and below the app/icon, created regardless
of wallpaper targets. For wallpaper targets supplied by Shell, disposable parents move
in the window transaction. Otherwise WallpaperDepth resolves a process-owned window
token on main once and coalesces platform zoom requests on the worker. This fallback
is not atomic with app surface frames and can be restricted by the ROM/live wallpaper.
No wallpaper offset is added by application depth. Icons in the dock are validated
against display bounds rather than the application's inset content rectangle.

## Interactive recents prototype

`RecentsAccess` captures an existing Shell `RecentsTransitionHandler` at registration,
with a known Dagger-provider fallback for already initialized/optimized SystemUI.
No global TransitionPlayer replacement is used. The earlier separate SystemUI gesture
monitor was removed after InputDispatcher logs proved that Quickstep pilfer cancelled
it. A Quickstep hook validates the exact OtherActivityInputConsumer input, completion,
cleanup and monitor contracts before installing. It leaves unsupported methods alone.

An input-only service protected by MONITOR_INPUT authenticates the configured system
Launcher3 UID and hands it only SystemUI's `IQuickstepInput` capability. It exposes
no surfaces or animation commands. SystemUI independently repeats caller validation
on every input method. The separate STATUS_BAR_SERVICE animation endpoint still
requires platform-signed SystemUI. The module/launcher signer match is checked before
binding either companion service.

Before constructing the stock input consumer, the hook enables its existing deferred
start argument. Stock sees DOWN exactly once; after stock squared touch slop the module
locks direction. Horizontal/diagonal streams continue through the stock deferred path.
Upward streams synchronously request admission on a SystemUI Binder thread; that
thread never waits for SystemUI's main/Shell executor. Admission checks enabled client,
portrait/default display, bottom edge, gestural navigation, Ioncher HOME, unlocked
keyguard and a fullscreen standard app. SystemUI prepares a typed runner, input order,
process-death recipient and 1500 ms startup timeout before returning a nonzero ID.
Only then does Quickstep suppress stock input handling. Refused admission leaves the original stream running normally, once. No system_server hook or stock TransitionPlayer replacement
is used. This admission transaction and privileged task queries still need physical
latency/ANR stress validation; synchronous IPC is limited to initial admission.

For admitted gestures SystemUI starts one Shell Recents transition with transient
launch/source options; stock Quickstep never creates its competing transition. MOVE,
UP and CANCEL use one-way IPC with bounded coordinates, monotonic times, session IDs
and terminal-event ordering. Gesture policy consumes every ordered input sample before rendering is coalesced. Quickstep pilfers through the same monitor delivering the stream after upward
slop, then cleans up its consumer on release. A lifetime Binder stays alive through
settlement. Opening HOME leashes are shown explicitly. At overview, Shell grants
focus via setInputConsumerEnabled; the stock recents input receiver forwards bounded
single-pointer events to the active launcher overview. Its original receiver still
acknowledges input normally. On consumer replacement, only old resources are recycled; the new consumer
is not reset. Binder death, timeout and errors cancel the session; a later DOWN can
use stock again. Published sessions have a 15 s watchdog. The launcher coalesces surface
progress to Choreographer frames. A same-process typed runner avoids copied hidden
AIDL transaction numbers. Unknown contracts leave stock input handling untouched.

The adapter wraps eligible app layers under Shell's disposable animation leashes.
Only wrapper capabilities cross Binder. Preparation, restore and completion run
on Shell's executor. Binder death, cancellation and timeout converge through an
atomic completion gate. The client presents live-target overview slots, animates
wrappers on Choreographer, and requests HOME, cancellation or selection through an
authenticated session. Rectangles are interpolated in screen space with a uniform
scale plus centered crop, not independent X/Y distortion. Release/retarget starts
at the last displayed rectangle. Drag updates are coalesced to Choreographer frames.
Scripted HOME/cancel/overview cycles and real-UID input relay were exercised against
Android 14 WMShell in an emulator harness. This is still a prototype: real
finger/Quickstep arbitration, a full recent-task history, dismissal and PiP handoff
remain unverified.
Shell remains responsible for keyguard, split screen and transition completion.

## Rendering

Android renders the selected static/live wallpaper. There is no custom GLES backdrop.
Native springs drive platform views on Choreographer frames, preserving accessibility
and AppWidgetHost behavior. The full-width pager is retained across catalog updates;
icon cells fill its viewport instead of scrolling inside a short fixed-height grid.
Re-grabbing a moving page stops at its current position. Library animation has a
single owner; resume no longer starts a competing scale/alpha animation.
The sheet uses its full height as gesture travel, matching its rendered displacement.
Only a claimed vertical drag stops the spring; child taps/scrolls do not. Pages consume
touch slop before moving, track each input event once, and catch taps during settling.
UI springs use critical damping to avoid the former endpoint bounce. Supported launches use the ticket-driven SystemUI window adapter. Public source bounds
and ActivityOptions remain available without a bridge. Page return preserves the current
workspace; icon destinations are captured before desktop transforms, so they do not
move during settlement. Wallpaper offsets follow each pager frame. Workspace RenderEffect
and public window blur-behind are reset on completion/resume; compositor blur is optional.
This is not yet a fully native Vulkan desktop renderer. No busy 120 Hz loop, priority
hacks, global animation-scale changes or SurfaceFlinger patches.

## Motion and placement contracts

`MotionTiming` has host-JVM-testable cubic Bézier and Hermite curves, monotonic endpoints
and zero terminal speed. `FrameMotion` uses the owning looper and a generation token to
avoid callbacks after close/restart. The UI/native springs remain used by pages and
drawer. Window and recents settlement have finite duration instead of waiting for an
asymptotic spring threshold. Gesture frames never use elapsed-time interpolation.

`OverviewGeometry` defines aspect-preserving centered cards for both publication and
layout, removing the fallback-to-layout jump. Recents uses SystemUI's bounded cached
icon geometry; the workspace can be hidden or still resuming. Geometry freezes at
release, and app content crossfades to real icon artwork at the end of HOME settlement.
Depth/panel progress have independent endpoints: HOME/CANCEL reset depth, overview holds
it. Public wallpaper offsets change only while paging. Framework zoom uses SystemUI
window tokens, never a token borrowed from the launcher. No scheduling policy changes.

Library long press starts a local Android drag with a view shadow and app-key localState.
The library closes, the root accepts drop events over the current WorkspaceGrid, edge
hover switches pages, and a temporary page permits overflow. `WorkspacePlacement` keeps
explicit empty slots, so a chosen cell is not compacted away. A cancelled drag changes
no workspace data. Successful drop saves one app occurrence and rebuilds the workspace.
