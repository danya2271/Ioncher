# Architecture and boundaries

## Why not blindly adopt the supplied design

WMShell handles many transitions, but the navigation gesture input consumer and
interactive recents animation normally involve the selected Quickstep provider.
Hooking `DefaultTransitionHandler.startAnimation` does **not** by itself implement
swipe-to-home or make a third-party app the overview provider.

DexKit finds bytecode candidates, not semantic compatibility. Android 15/16/17,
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
2. A modern libxposed module loads only in `com.android.systemui`.
3. It discovers and validates the default transition handler; observation hooks
   call the original exactly once.
4. An explicitly bound launcher service authenticates the SystemUI UID.
5. Metadata-only notices are sent asynchronously; the hook never claims ownership
   or exports a system window in this first development revision.
6. The protocol reserves capability-gated transition handoff. Capability negotiation
   currently advertises observation only.

## Future owned-transition path (not enabled)

Before `startAnimation` can return true without invoking stock animation:

* an authenticated, protocol-compatible foreground client must be ready;
* unsupported keyguard, PiP, split-screen, remote or merged transitions are excluded;
* start transaction, finish transaction and Shell callback remain owned by SystemUI;
* install a bounded watchdog and Binder death recipient **before** handing off;
* post all transaction/finish work to Shell's executor;
* finish/cancel/death/timeout must converge on an exactly-once completion;
* release only module-owned SurfaceControl copies;
* merge, consumption, rotation and launcher restart need explicit policies.

The launcher never owns WMShell's final callback. The watchdog does not assume a
particular system timeout. Never replace TransitionPlayer globally to obtain recents.

## Rendering

GLSurfaceView renders an on-demand GLES3 backdrop; native springs drive platform
views on Choreographer frames, preserving accessibility and AppWidgetHost behavior.
This is not yet a fully native Vulkan desktop renderer. No busy 120 Hz loop, priority
hacks, global animation-scale changes or SurfaceFlinger patches.
