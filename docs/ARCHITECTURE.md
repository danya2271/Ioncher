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
Shell starts its own recents transition. A same-process typed runner accepts its
controller and targets without copying version-specific hidden AIDL stubs.

The adapter wraps eligible app layers under Shell's disposable animation leashes.
Only wrapper capabilities cross Binder. Preparation, restore and completion run
on Shell's executor. Binder death, cancellation and timeout converge through an
atomic completion gate. The client presents live-target overview slots, animates
wrappers on Choreographer, and requests HOME, cancellation or selection through an
authenticated session. This is a prototype: no complete drag/overview/selection
cycle has been validated, and it currently lacks a full recent-task history,
dismissal UI, PiP handoff and fully validated Quickstep input arbitration.
Shell remains responsible for keyguard, split screen and transition completion.

## Rendering

Android renders the selected static/live wallpaper. There is no custom GLES backdrop.
Native springs drive platform views on Choreographer frames, preserving accessibility
and AppWidgetHost behavior. The full-width pager is retained across catalog updates;
icon cells fill its viewport instead of scrolling inside a short fixed-height grid.
Re-grabbing a moving page stops at its current position. Library animation has a
single owner; resume no longer starts a competing scale/alpha animation.
This is not yet a fully native Vulkan desktop renderer. No busy 120 Hz loop, priority
hacks, global animation-scale changes or SurfaceFlinger patches.
