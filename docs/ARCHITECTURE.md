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

## Current data path

1. The launcher is a normal HOME app, independent of root.
2. A legacy Xposed or modern libxposed module loads only in `com.android.systemui`.
3. It discovers and validates the default transition handler; observation hooks
   call the original exactly once.
4. An explicitly bound launcher service authenticates the SystemUI UID.
5. Observation metadata is sent asynchronously. Default mode never claims transitions.
6. Explicit launcher settings select the experimental HOME or interactive-recents
   capability. Interactive recents takes precedence over autonomous HOME.

## Experimental HOME path (off by default; not tested with LSPosed)

The adapter claims only a two-task fullscreen transition to Ioncher on the primary
display. Unknown flags, layouts, multiple roots, rotations and keyguard fail open.
The following mechanisms are implemented but still need rooted device validation:

* an authenticated, protocol-compatible client must explicitly opt in;
* keyguard, PiP, split-screen, multiwindow and unknown changes are excluded;
* start transaction, finish transaction and Shell callback remain owned by SystemUI;
* install an 800 ms watchdog and Binder death recipient **before** handing off;
* post all transaction/finish work to Shell's executor;
* finish/cancel/death/timeout must converge on an exactly-once completion;
* wrap the app's leash in a disposable container layer; only that layer crosses Binder;
* client-side C++ spring drives public SurfaceControl scale/position/crop/alpha;
* SystemUI reparents the original app leash back and removes the container, so late
  client frames cannot change the original app;
* merge cancels the active animation; consumed transitions do not repeat Shell completion;
* launcher process death and client timeout converge on the same completion gate.

The launcher never owns WMShell's final callback. The watchdog does not assume a
particular system timeout. Never replace TransitionPlayer globally to obtain recents.
The HOME animation is autonomous after HOME appears, not interactive gesture input.
Some ROM transitions will not satisfy the deliberately narrow eligibility filter.
This path does not implement finger-driven input or custom recents.

## Interactive recents prototype

`RecentsAccess` captures an existing Shell `RecentsTransitionHandler` at registration,
with a known Dagger-provider fallback for already initialized/optimized SystemUI.
No global TransitionPlayer replacement is used. A primary-display input monitor
considers only bottom-edge, single-pointer gestures with Ioncher as HOME, an
authenticated opt-in client, gesture navigation, unlocked keyguard and a fullscreen app.
Quickstep's existing `startRecentsTransition` request is adapted only when an eligible
bottom-edge gesture is active. Its creator must match the ROM's configured recents
package. The adapter prepares the replacement HOME PendingIntent, runner, stock
cancellation contract and timeout before changing arguments. It retains the request's
transient-launch/source/timing options, calls the original Shell method exactly once,
and notifies the original runner of cancellation. Modern libxposed explicitly forwards
changed arguments to `chain.proceed(args)`; legacy callbacks edit `param.args`.
The input monitor no longer issues a competing second transition on MOVE.
A same-process typed runner accepts the controller and targets without copying
version-specific hidden AIDL stubs. Unknown contracts leave the request untouched.

The adapter wraps eligible app layers under Shell's disposable animation leashes.
Only wrapper capabilities cross Binder. Preparation, restore and completion run
on Shell's executor. Binder death, cancellation and timeout converge through an
atomic completion gate. The client presents live-target overview slots, animates
wrappers on Choreographer, and requests HOME, cancellation or selection through an
authenticated session. Rectangles are interpolated in screen space with a uniform
scale plus centered crop, not independent X/Y distortion. Release/retarget starts
at the last displayed rectangle. Drag updates are coalesced to Choreographer frames.
Scripted HOME/cancel/overview cycles and request adaptation were exercised against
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
UI springs use critical damping to avoid the former endpoint bounce. App launching
uses the platform transition rather than a forced tiny-icon scale-up animation;
a custom reversible app-open transition is not implemented.
This is not yet a fully native Vulkan desktop renderer. No busy 120 Hz loop, priority
hacks, global animation-scale changes or SurfaceFlinger patches.
