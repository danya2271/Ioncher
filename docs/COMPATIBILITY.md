# Compatibility and Trebuchet feature tracking

Updated: 2026-12-25. Version 0.1.41-dev, protocol 24, versionCode 43.
Minimum SDK 34, target/compile SDK 37. Update launcher, hook, provider and overlay together.

| Target | Build target | Standalone input handoff | Actual LSPosed gestures |
|---|---|---|---|
| Android 14 / API 34 | minimum supported | AOSP x86_64 lifecycle and channel tests passed | physical LSPosed gesture behavior unverified |
| Android 15 / API 35 | supported SDK range | runtime unverified | unverified |
| Android 16 / API 36 | supported SDK range | modern overview signature and RecentsDisplayModel adapter; runtime unverified | unverified; multi-display input ownership refused |
| Android 17 / API 37 | compile target | modern overview contract candidate; Launcher3 teardown runtime unverified | unverified |
| HyperOS / ColorOS / other OEM | no guarantee | unknown layouts keep stock | no OEM bypass |

## Current 0.1.41 — interrupted gestures and missing shortcut tiles

The Shell recents runner can receive `onTasksAppeared` midway through a merge.
When an unrelated app opens (e.g. Settings from Quick Settings), Ioncher leaves
that task to Android and queues controller completion behind the current Shell
callback. Frame delivery still runs inline on the proven Shell thread. A fresh
monitor DOWN clears an abandoned drag, not a released or retargeted gesture.
At the 32-task query limit the adapter accepts an explicitly focused, eligible
fullscreen task; it does not guess from visibility on a truncated list.

HOME now reads its own Android pins even if the workspace has no shortcut keys.
Missing keys fill empty cells before extending the workspace, without moving
existing tiles or discarding unavailable profile slots. Pinned-only actions are
also eligible for the app menu. This cannot recover shortcuts Android no longer
lists for Ioncher, another launcher's pins, or an app's internal “already added”
flag. Private Space remains unsupported.

AOSP Android 14 x86_64 reproduced the stuck controller and the missing tile.
The reported physical SystemUI restart has no device crash trace yet. Physical
LSPosed injection, OEM merge ordering, Android 15–17, work profiles and the real
ProxGram publisher are unverified.

## 0.1.40 — workspace dragging, shortcut placement and animation

A stationary long press opens an in-window menu. Moving past the system touch
slop dismisses it and transfers the same gesture to the workspace. Existing
icons, pinned shortcuts and folders can move between cells and pages. Holding
at the edge turns the page. A valid drop saves the placement; cancellation and
out-of-grid drops leave the layout unchanged. The system pin confirmation
activity passes a one-use, in-process request to HOME. Only dropping the
preview or choosing automatic placement accepts it. This does not require the
root bridge, and shortcut actions still use `LauncherApps.startShortcut`.

Protocol 24 adds a dedicated shortcut animation request. The launcher publishes
separate opaque tile keys, bounds and artwork. On compatible builds the hook
uses a launch cookie to match a fullscreen primary-user task and its subsequent
return, never package identity alone. It does not resume the package's main
activity in place of a shortcut. Missing artwork, absent bridge, hidden API
mismatch or a missing cookie can leave the launch to Android. Update launcher,
hook, provider and overlay together.

AOSP Android 14 x86_64 was tested with an independent shortcut publisher and a
live WMShell fixture. Physical LSPosed timing, ProxGram itself, trampoline and
cross-package shortcuts, work profiles, rotation during a drag, Android 15–17
and OEM handling of launch cookies remain unverified.

## 0.1.39 — overview exit and pinned shortcuts

On return to HOME, the launcher waits for the transparent overview window and
restored desktop to submit their final buffers before dismissing the dialog.
The existing 240 ms ViewRoot fallback bounds this wait. When opening a task
from a card, Shell still gets its finish callback immediately. The launcher
releases the overview on commit of the transaction hiding HOME, with a 160 ms
fallback. Cancellation and gesture handoff do not wait for this commit.

The default HOME handles Android's `CONFIRM_PIN_SHORTCUT` request with user
confirmation. Shortcut tiles use the profile serial, package and opaque ID,
keep their workspace cell, and launch via `LauncherApps.startShortcut` without
resuming the package's main task. The context menu supports published dynamic
and manifest shortcuts. This needs shortcut host permission, not root or the
SystemUI bridge. The bridge protocol remains 23.

AOSP Android 14 x86_64 was tested with a separate shortcut publisher, not the
actual ProxGram action. Work-profile and OEM pin flows, Android 15–17, physical
LSPosed timing and whether every display is free of a last-frame flash remain
unverified. Private Space shortcuts are not supported.

## 0.1.38 — expand a recent-task card into the live app

Selecting a supported fullscreen task from overview opens its real WMShell leash
from the tapped card's current screen bounds and corner radius. It stays opaque
and expands to fullscreen with the shared opening spring, without workspace
icon artwork or another wallpaper zoom. The overview remains underneath until
the final compositor commit and Shell completion; missing callbacks recover
through the existing watchdogs. HOME history and adopted app-origin overview
use the same task-open path. A selection received during app-origin entry waits
for that overview's handoff instead of launching over a live recents controller.

Protocol 23 adds bounded card coordinates and radius to the catalogue selection
command. Update launcher, hook, provider and overlay together. The task is
revalidated against the current-user catalogue; a one-use launch request must
match its task ID, user and package before the window adapter takes ownership.
Unsupported display/rotation/window layouts or a disconnected bridge leave
Android's original transition in place. Actual pinned PiP transitions are not claimed.

Android 14 x86_64 live InputDispatcher/WMShell checks confirm central and exposed
side cards from HOME and app-origin overview, correct initial bounds/corners,
intermediate expansion, task focus, layer cleanup and restored stock input.
The fixture does not install LSPosed. Physical frame pacing, snapshot-to-live
pixel continuity, cold task restoration, Android 15–17 and OEM layering remain
unverified. This is not universal gesture or Trebuchet parity validation.

## 0.1.37 — normal HOME settle when PiP is not auto-entering

Saved PiP parameters no longer bypass the close-to-HOME animation. Only the
collected foreground closing target with both `allowEnterPip` and
`isAutoEnterEnabled()` uses the direct system PiP handoff. The regular animated
HOME path still sends user-leave after settling: legacy apps can enter PiP then.
Neither overview nor cancellation requests PiP. No app-specific rules or
changes to ordinary fullscreen transition admission were added.

Verified with a configured but idle test app and automatic and legacy PiP on
AOSP Android 14 x86_64. YouTube itself, physical LSPosed gestures and Android
15–17/OEM behavior remain unverified. This fixes the skipped ordinary close,
not the visual continuity of the final platform PiP animation. Protocol stays 22.

## 0.1.36 — fullscreen PiP apps follow the gesture

A fullscreen app with PiP parameters now uses the same live finger tracking as
other fullscreen apps, including wallpaper and blur. On HOME release, Android
chooses whether to enter PiP: the owned Shell controller finishes with a
user-leave hint, without a second HOME launch or an Ioncher close-to-icon
animation. A fast HOME release can wait for Shell targets under the existing
startup watchdog. Overview and cancellation do not request PiP; pinned and
split-screen windows are still outside fullscreen admission.

The Android 14 x86_64 fixture exercises automatic PiP, legacy user-leave PiP,
and saved parameters that do not trigger PiP. The platform owns the final PiP
animation. Emulator recordings still show a short fullscreen reappearance during
the system PiP handoff; this revision fixes finger tracking, not seamless PiP
settlement. Physical devices, LSPosed, Android 15–17 and OEM builds remain
unverified. Protocol remains 22.

## 0.1.35 — wallpaper moves with the overview card

On supported app-origin overview gestures, wallpaper now returns from the released
zoom to its resting scale on the same frames that settle the live app into its card.
The wallpaper is already at rest when the snapshot crossfade starts. Shell's blur
still waits for the replacement overview frame; waiting for a snapshot no longer
holds the zoom. Opening, HOME return and ordinary HOME history retain their curves.

Protocol 22 carries a separate card-travel fraction: update launcher, hook, provider
and overlay together. With disposable wallpaper layers or a compositor mirror,
zoom is submitted with the task transform; the platform fallback still has Android's
zoom limit and asynchronous timing. AOSP 14 emulator tests are not validation of
physical LSPosed pacing, live wallpapers, Android 15–17 or OEM builds.

## 0.1.34 — app-to-overview handoff

Releasing a supported app gesture settles the live task from its last Shell pose
into the same bounds and corner radius as the overview card. Snapshot arrival no
longer fades a moving app. The final overview window is laid out without taking
input, and the live task and Shell backdrop stay in place until it draws the
aligned preview and its own background blur. Then the transient surfaces fade
out and wallpaper returns to its resting scale. Shell completes after the final
surface transaction is confirmed; missing draw/commit acknowledgements recover
without adopting the incomplete overview. HOME history reuses that panel and
window rather than replaying its entry animation.

Protocol 21 adds the overview handoff fraction to recents frames; update all
companions together. This was exercised on AOSP Android 14 x86_64 with real
InputDispatcher and WMShell and a test provider fixture. Physical LSPosed gesture
arbitration and frame pacing, Android 15–17 and OEM window layering/blur remain
unverified. Android may disable cross-window blur or supply only a placeholder
for the task; no fresh screenshot is requested.

## 0.1.33 — tap to interrupt the live HOME return

An app tile can be tapped before the closing gesture animation completes. The
configured input provider uses its existing monitor even before the recents
consumer gets focus. On supported stock Quickstep builds the existing monitor
relays an admitted HOME tap; the named consumer also works if it receives the
stream. Only current workspace/dock app tiles on the primary portrait display
are eligible; navigation, ordinary HOME, other profiles and PiP retain their old
paths. The launcher revalidates the tile and never waits for the overview UI to
finish a frame. A cancelled tap or an expired admission resumes the return.

The closing pose and its blur/zoom coast to rest over at most 64 ms. The same
task reverses from the displayed pose; a different app opens from its own icon
while the old task finishes returning. Ordinary timings and profile defaults
are unchanged. Protocol 20 changes the HOME tap bridge; update all companions.
Actual LSPosed hooks, OEM input focus/order and physical smoothness remain
unverified. See the Android 14 live InputDispatcher/recents fixture results in
`docs/VERIFICATION.md`.

## 0.1.32 — unified overview and interruptible HOME return

When started from HOME, the overview cards rise, grow and fade into the stack.
Task removal preserves each remaining card's displayed position and scale on the
first frame, then animates the gap closed. A rejected removal restores the card.
When started from an eligible fullscreen app, the live transition still follows
the gesture. The overview endpoint fades the live task layers into the catalogue
and completes the Shell controller without a user-leave hint. The same visible
panel is then adopted by ordinary HOME history, preserving its selected page and
cached thumbnails. Both paths use the same task selection and dismissal commands
once settled. The catalogue still excludes pinned, off-display, or other-user
tasks and uses Android-provided sanitized snapshots. If a safe snapshot is not
available, the normal placeholder is shown rather than capturing the task.

A launch during a live HOME return can reverse the same task or add a different
fullscreen opening task while the outgoing task continues to its icon. The first
frame uses the presented geometry/backdrop. If the closing endpoint was submitted
but not accepted yet, an admitted launch invalidates that old acknowledgement and
its fallback. A pending claim does not freeze the closing motion. Merged ordinary
window transitions can also preserve the live pose and artwork when opening again.
Shell still owns the lifecycle, and unsupported targets or expired admissions fall
back to platform completion. Existing PiP handling remains in place.

Default animation profile: opening zoom +40%, closing zoom +34%, blur 95%, speed
80%. The normal opening and closing durations at 80% are 475 and 325 ms. Saved
profiles are not migrated or overwritten; reset restores these new defaults.
Protocol 19 adds the settled-overview acknowledgement and panel handoff event.
Update the launcher, hook, provider and overlay together. The Android 14 emulator
checks catalogue adoption, card motion and repeated-launch/commit ordering with
fixtures; no physical LSPosed compositor or Android 15–17/OEM runtime verification
was performed.

## 0.1.31 — restored window motion and live animation settings

The original 5.2 Hz opening spring, ordinary quadratic close, and velocity-aware
HOME settlement replace the slow ease-in-out window trajectory from 0.1.30. At
100% speed their timing remains 380 ms open, 260 ms close and 140–260 ms on release.
Wallpaper zoom and blur still run independently to the endpoint, now with quadratic
ease-out: marked movement at the start and a flat endpoint slope. A direct test
compares the default window geometry with the previous curves. The 64 ms blend for
an interrupted launch, existing icon leases, and PiP admission are retained.

**Анимации приложений** in launcher settings controls opening zoom (0–40%, default
40%), closing zoom (0–40%, default 28%), blur (0–100%, default 100%), and animation
speed (80–140%, default 100%). The speed control scales timed transitions, not raw
finger movement. Slider changes and reset apply without a launcher or SystemUI
restart: the launcher persists a local preference and sends the latest bounded
profile over the authenticated bridge on change. A reconnect reads it once before
custom transitions are admitted. Transitions capture the profile at start so a
setting change does not jump the pose or change the completion deadline mid-flight.
The frame path has no new preference reads, settings Binder calls, or polling.
Without the bridge, settings are saved and ordinary HOME remains usable; ROMs without
compositor access still limit wallpaper zoom to the available range.

Protocol 18 adds the profile exchange and is incompatible with protocol 17. Update
all companion packages and reload injected processes once after installation;
subsequent slider changes require no restart. The Android 14 emulator verifies live
slider dispatch and the bounds/UID checks. It does not test LSPosed injection,
physical frame pacing, or Android 15–17/OEM rendering.

## 0.1.30 — cubic window transitions and overlapping HOME return

The Shell and launcher window paths, HOME gesture settlement and live-task reopen
sample a common cubic Hermite curve in C++, with a validated Java fallback. At rest
this is `3t² − 2t³`; settlement bounds the first Bézier control rectangle and comes
to rest at the exact endpoint. Ordinary timing stays 380 ms open and 260 ms close,
with 140–260 ms for gesture release. A live reversal blends a braking continuation
into the new trajectory over 64 ms within the settlement budget. It retains the
rendered pose and bounded velocity when the incoming finger progress is already
nonzero, including when the user releases before the new targets arrive.

For the compatible single-task fullscreen case, request Shell Recents while the
opening window is still animating. On an offer to merge the exact pending request,
validate the same app and HOME layers, then yield the previous transition with its
current pose. Only one compositor path writes the surfaces; the in-process handoff
can reuse the blur, wallpaper mirror and exact icon layer. The incoming icon lease
is queued before dropping the outgoing lease, and the final frame still waits for
HOME icon reveal or its existing recovery timeout. Unknown targets retain the
ordinary Shell lifecycle; no change to PiP admission, input decisions or stock HOME.

Opening wallpaper eases from 1× to 1.40×. A fresh HOME return eases from 1.28× to 1×.
A reversal blends the current zoom and blur separately with their current velocities,
without resetting either to the fresh HOME value. Android's platform zoom fallback
scales the two amplitudes proportionally to its available range rather than clipping
early. Wallpaper engine selection and the 14-number wire snapshot are unchanged.

Tests cover the C++ and JVM trajectories, JNI parity, exact pending-token and
fullscreen-layer matching, release before targets and exactly-once completion. The
Android 14 emulator runs fixtures without LSPosed injection. Actual on-device merge
order, visual smoothness, and Android 15–17/OEM rendering remain unverified. Protocol
17 is unchanged; update all companion payloads together.

## 0.1.29 — 40% centered zoom for static and live wallpaper

The native backdrop clock is unchanged. The compositor scales the actual wallpaper
by `1 + 0.40 × depth` about the viewport center; blur opacity and geometry still
share one Shell transaction. The supported fullscreen opening endpoint is 1.40×,
and the return starts at that same scale and finishes at 1×. The enlarged layer is
shown only in the transition, not left above other windows after completion.

Use a distinct Shell wallpaper target when available. Otherwise, on the primary
unlocked SystemUI session, preload one detached live SurfaceFlinger mirror through
WindowManager's existing wallpaper-mirror API off the Shell thread. One transition
at a time borrows it; it is detached on cleanup and invalidated on wallpaper,
configuration, user, screen-off or eligibility changes. It tracks the source engine's
buffers, including live-wallpaper updates. There are no per-frame wallpaper IPC calls,
bitmap readbacks, texture uploads or new blur kernels on the compositor path. The
handle stays in SystemUI and is never sent to the launcher or stored on disk.

If the ROM denies mirroring, no wallpaper is drawable yet, or no suitable Shell
layer exists, retain the inverted platform zoom fallback. It spreads the supported
range over the full animation rather than saturating early (approximately +10% on
the AOSP Android 14 emulator). A replaced or protected layer and OEM-specific
wallpaper engines may limit the effect. No system_server hook, resource override,
SELinux change or new provider permission is required.

Android 14 emulator tests cover cache reuse and invalidation. A separate isolated
fixture verified 1×/1.20×/1.40× by comparing displayed pixels, including fresh frames
from a test live wallpaper through the same mirror. Fixture results are not physical
LSPosed timing or OEM compatibility evidence. Physical smoothness, Android 15–17 and
OEM behavior remain unverified; protocol 17 is unchanged.

## 0.1.28 synchronized wallpaper zoom and blur

Eligible window opens and returns sample one native smoothstep over the full
animation (380ms opening, 260ms closing). It drives actual blur-region opacity and
centered wallpaper enlargement from 0 to +4.25% (half the former +8.5% limit), then
back to zero on HOME. The same normalized curve drives gesture release for its existing
140–260ms settlement; an uninterrupted drag starts at the open-app backdrop, and
interruption, re-catch and a joined launch reuse the currently presented depth. The
app/icon trajectory, animator admission, touch dispatch and icon leases are unchanged.
Overview cards and the foreground app are not blurred by the backdrop effect.

When Shell includes a wallpaper target, the effect scales its disposable wrapper in
the surface transaction. Otherwise it coalesces the system zoom-out request on a
SystemUI worker, using a primary-display bar window from its own WindowSession. On
AOSP, 1 means scale 1; scale is computed against `config_wallpaperMaxScale` so the
request matches the wrapper's range when the available zoom supports it. Successful
opening keeps the zoom request at its open endpoint without keeping a transition
surface or blur layer alive. HOME clears the animation to its baseline, and loss of
bridge/HOME eligibility withdraws the system request. The fallback is asynchronous;
other windows' zoom requests, OEM restrictions and live wallpapers can affect it.

Only AOSP Android 14 emulator instrumentation without LSPosed was run. Tests cover
the numerical trajectory, endpoints, handoff and regressions, not visible compositor
pacing or the SystemUI wallpaper token on a physical device. Physical LSPosed, OEM
wallpaper/blur and Android 15–17 remain unverified. Protocol 17 is unchanged.

## 0.1.27 smooth closing blur

User testing reported abrupt blur removal in 0.1.26. The near-icon coverage curve held
full blur until the short edge fell below three icon sizes. Combined with the fixed
blur region's opacity smoothstep, this compressed visible clearing into a short part of
the already fast close. The native HOME envelope now captures the remaining short-edge
gap to the icon and fades throughout that gap. Its square-root correction compensates
for quadratic ease-out geometry; the existing compositor-opacity smoothstep then yields
a broad smooth fade rather than two nested late curves. A fresh 260ms quadratic close
has 50% composed blur at 130ms, flat opacity slopes at both ends and exact zero at HOME.

Window and gesture closes use the same envelope. Incoming blur strength is retained at
release, re-catch, opening reversal and numeric handoff; a partial or fast close uses its
own remaining gap, not a fixed icon-sized interval. Opening blur, app/artwork blend,
window geometry and duration, gesture decisions, input dispatch, layer order and the
icon-free/revealed-frame acknowledgement paths are unchanged. No extra animation tail
or completion delay is introduced. The numeric state is still bounded and caller-owned;
its HOME anchor is now a size gap (at most 32768), while other modes retain unit depth.
Java fallback and JNI use the same formula. No surface capability or private pointer is
added to the native core; normal HOME without the bridge is unaffected.

Host/JVM tests sample composed blur along production quadratic and gesture trajectories
at 60/90/120Hz, including fast settlements and short remaining gaps. Android tests require
working JNI in both APK processes. These are mathematical/contract checks, not proof of
physical blur quality. Only an AOSP Android 14 emulator without LSPosed is connected;
physical LSPosed composition, OEM blur support and Android 15–17 remain unverified.
Protocol 17 is unchanged; update all companion payloads together.

## 0.1.26 closing blur and response

The recents effect layer previously sat below HOME; it could blur wallpaper but not the
desktop buffer above it. Its strength also followed desktop depth down throughout HOME
settlement. Closing now places the effect above HOME and below app/artwork, ramps blur
early during DRAG, and retains inherited strength until the window is near icon size.
The HOME endpoint clears blur. Non-joined RECENTS/CANCEL moves the effect below HOME so
its overview cards remain sharp. Normal window close uses the same size envelope; the
ordinary fresh window-opening depth curve and 260/380ms timing remain unchanged.
Re-catches, merged owners and window-to-gesture handoffs copy only bounded numeric blur
state; opening reversals anchor the presented strength instead of jumping to depth.

C++ computes size-driven alpha/corners and the blur envelope/opacity; caller-owned small
numeric buffers and stack-only JNI copies avoid per-frame native allocation. Android
Binder, Choreographer, private framework reflection, SurfaceControl, input ownership and
completion/watchdogs remain in systemui-hook. Java reference math remains as a validated
fallback when the native library cannot load; standalone HOME is not made dependent on JNI.
No new private native pointers, surface-handle storage, scheduler or SELinux change is used.

The first target-ready sample, release and first re-catch pose publish immediately on
Shell rather than waiting for another vsync entry. Ongoing MOVE remains coalesced to the
frame clock. Inline dispatch requires the exact executor/Looper pair observed during a
live start request; unknown/replaced executors and foreign callers retain Shell's queue.
Recovery and completion still enqueue. Optional catalogue work follows the start request.
Diagnostics record admission, target-ready, input-queue and first-frame intervals, not
surface capabilities. These changes remove local waits, not WMShell target acquisition,
input direction lock/slop or HOME's icon-free/revealed-frame acknowledgement.

No physical LSPosed phone is connected. Real gesture latency, blur composition/pacing,
rapid merged-window/PiP handoff and OEM cross-window blur support still require device
verification; the AOSP 14 emulator does not establish injected visual quality. Android
15–17 remain unverified. Protocol 17 is unchanged; update companion payloads together.

## 0.1.25 size-driven icon morph

Window and gesture HOME settlement now share a size-driven app/artwork blend. App content
stays opaque while the short edge is above 2.4 times the destination icon size; during the
near-icon interval it fades over the exact icon backing. The backing is below the app
rather than independently faded above it, avoiding a source-over opacity dip. Artwork
scales with the compact window in that interval and reaches the exact destination size.
Screen-space corners develop early into a card and approach the icon fraction as the
window shrinks. Reversal preserves the current visible alpha and radius; opening and
closing geometry, duration, input slop, HOME depth, wallpaper zoom and blur are unchanged.

Protocol 17 adds one-image artwork publication (immutable 192x192 software ARGB, at most
128 cached entries), authenticated as the launcher and copied by SystemUI. Launcher and
transition use the same painter for LauncherApps activity icons, adaptive masks and badges.
The visible tile's activity, not the first activity/package icon, supplies publication;
launch artwork is submitted before the ticket. Each worker freezes its immutable image
before a later alias can replace the cache. Images contain only icon artwork, not task
screenshots or surface capabilities. Loading/rasterization remains off the frame path.
A missing/non-clonable image keeps app content visible instead of fading into a blank slot.

Android 14 emulator tests verify shared painter pixels, adaptive masks, activity image
selection, bounded copied payloads, size-driven alpha/corners, reversals and prior endpoint
handoff/PiP/input recovery. Physical LSPosed appearance, OEM icon theming, other Android
versions and compositor frame pacing remain unverified. The final .22 corner fraction is
an approximation of the window-to-icon shape; the exact adaptive silhouette is carried
by the icon pixels, not by replacing SurfaceControl's mask. Update all companion payloads;
protocol 16 is refused. No system_server, TransitionPlayer, SELinux or scheduler change.

## 0.1.24 terminal icon handoff

User testing of 0.1.23 reported an icon blink while minimizing. That revision removed
transition artwork before requesting HOME's icon restoration, leaving an icon-free
buffer visible for at least one asynchronous IPC/draw interval. Protocol 16 separates
hidden leases from reveal-frame acknowledgements: empty packages remove a lease and
optionally acknowledge the resulting icon-bearing frame. A reveal acknowledgement must
not create another hidden lease.

A normal window HOME return retains terminal artwork while all releasing group members
request their HOME frame, then cleans children before the playing root. Superseded leases
in the same group are released with the final return. Gesture-recents likewise waits only
after submitting a terminal HOME pose, not on early cancellation or an opening app. The
normal cleanup/watchdog path remains bounded to 160ms for a lost reveal acknowledgement;
late or duplicate callbacks cannot finish Shell twice. Other live leases keep their icons
hidden, so restoring one transition cannot expose the icon of another active transition.

Android 14 x86_64 tests exercise reveal drawing, delayed/duplicate acknowledgements,
recovery and session-controller completion ordering. No physical LSPosed device is connected;
the end-to-end visual result, OEM buffer ordering and Android 15–17 remain unverified.
Frame-submission acknowledgement is not a physical display-present fence. Update launcher,
the selected hook flavor, provider and overlay together; protocol 15 is refused.

## 0.1.23 fullscreen PiP close and icon lifetime

The collected fullscreen CLOSE/TO_BACK transition no longer reuses the pre-HOME PiP
policy. `pictureInPictureParams` can remain configured without actual PiP entry; its
presence previously rejected the ordinary return-to-icon animator. Current transition
admission checks every task change, including non-independent children, and refuses
pinned/multiwindow, app CHANGE, rotation and unknown flags before surface acquisition.
Actual PiP transitions stay with WMShell. The pre-HOME gesture policy remains conservative
for configured auto-enter and legacy `onUserLeaveHint` players; this is not custom
finger-tracked PiP animation and does not suppress platform PiP behavior.

Protocol 15 adds bounded, authenticated HOME icon leases and an icon-free frame submission
acknowledgement. Workspace, dock and folder preview artwork is suppressed without changing
View geometry, alpha, visibility or click handling. Separate window/recents namespaces and
IDs keep old completion from revealing a successor's icon. Rebuild/recreation reapplies
leases; bridge loss, cleanup and bounded expiry restore normal HOME. Live windows/recents renew
their leases off the frame path. Closing/recents masks the stale HOME buffer until acknowledgement;
OPEN does not wait on the renderer of an already hidden HOME. Shell removes temporary
artwork before releasing the icon lease, with commit acknowledgement and bounded recovery.
The acknowledgement proves HOME submitted an icon-free frame, not physical display
presentation. Update launcher, the chosen hook flavor and provider/overlay together.

Android 14 x86_64 regressions validate synthetic task/transition parsing, icon pixels,
unchanged bounds, overlapping IDs, stale readiness, lease renewal, cleanup and rebuilds.
No physical phone/LSPosed injection is connected for this revision. Real video-player
legacy/auto-PiP handoff, rapid entry/expansion, frame pacing and OEM buffer/transition
ordering remain unverified; Android 15–17 remain unverified. No system_server hook,
TransitionPlayer replacement, SELinux policy or CPU/GPU scheduling change is used.

## 0.1.22 HOME gesture admission

Provider input selects HOME history or an app gesture using one foreground-task snapshot,
which app admission also uses for fullscreen and PiP classification. HOME history avoids
another synchronous foreground lookup on the direction-lock sample; it still revalidates
foreground HOME before publishing the catalogue. Re-catching an owned session keeps the
existing motion/ownership path and does not query a new foreground task.

The stock Quickstep Binder relay refreshes configured component, system privilege and UID
at handshake/new-gesture admission. Every subsequent touch sample still checks the caller
UID, but does not query PackageManager. A failed refresh invalidates the cached identity.
HOME PendingIntent preparation runs on the captured Shell executor with cancellation
checks before preparation and invocation; watchdog/controller completion remains required.
HOME history does not hold a Shell transition open. Its recovery timeout is armed before
the asynchronous catalogue load. No gesture slop or native animation duration was shortened
in this revision.

Timing diagnostics now separate DOWN-to-admission, DOWN-to-first-surface,
release dispatch, release-to-commit and release-to-cleanup. They contain only timing and
state, never surface capabilities. Physical gesture latency and visual smoothness have not
been measured for this revision: ADB currently exposes only an AOSP Android 14 emulator
without LSPosed injection. Android 15–17 and OEM input layouts remain unverified.

## 0.1.21 motion, quick switch and PiP

PiP manifest declarations alone no longer route a fullscreen HOME gesture to the stock
launcher path. For a fullscreen task, the hook checks the current window mode, manifest
capability and live `TaskInfo.pictureInPictureParams`; active pinned tasks and tasks with
configured PiP arguments retain WMShell's HOME/user-leave flow. This keeps auto-enter and
legacy/manual PiP behavior on the platform path while allowing ordinary fullscreen apps
such as Telegram and Chromium to use the live Ioncher gesture controller. Unknown task
metadata fails open to WMShell.

Live-task return matching resolves launcher aliases to their target activity and compares
against bounded exact live task components. It avoids admitting a different task merely
because it has the same package. Dock and workspace tiles use the same launch handler and
submit the tapped icon's visible bounds.

Validation on 2026-12-08: `ANDROID_SERIAL=emulator-5580 ./build.sh --device-tests` passed
native CTest **5/5**, JVM tests (launcher 34, bridge 34, hook 20 per LSPosed flavor),
Android 14 / API 34 instrumentation (launcher **50**, hook **68**, provider **2**), lint,
packaging, signer, alignment and checksum verification. ADB exposed only an AOSP emulator;
no LSPosed hook was loaded there, so injected gestures and visual return-to-icon animation
remain unverified on physical hardware. Android 15–17 and OEM behavior remain unverified.

PiP manifest declaration and live-parameter handling is based on the AOSP 14 `Task.fillTaskInfo`
contract; instrumentation validates synthetic metadata, and a separate platform-signed probe
validated real AOSP 14 task classification, switching, auto-PiP HOME and expansion. Neither
validates vendor-specific hidden-field layouts or injected gesture animation. Failure to
read these fields retains the platform transition. The provider remains opt-in, and
configured-provider physical gestures still need validation. No system_server hook,
TransitionPlayer replacement, SELinux or scheduler change is used.

## 0.1.20 motion, quick switch and PiP

0.1.20 removed the manifest PiP declaration from fullscreen transition selection but kept
a manifest-only HOME gesture diversion; it did not resolve the dock return issue for PiP-
declaring apps. That incomplete build is superseded by 0.1.21.

## 0.1.19 motion, quick switch and PiP

PiP capability alone no longer excludes fullscreen app-opening transitions from the
Ioncher window adapter. The earlier broad capability check also rejected normal launches
of PiP-capable apps, which could make dock icons appear to bypass Ioncher motion. Once a
validated fullscreen closing transition belongs to a PiP-capable app, it remains on the
platform path to preserve auto-enter and user-leave behavior; pinned windows are rejected
separately by the fullscreen-mode checks. Dock and workspace tiles share the same launch
handler, which submits the pressed icon's visible screen bounds as its short-lived ticket.
An Android instrumentation regression compares those bounds for the same app placed in
both locations. Device-level visual confirmation still requires LSPosed and a physical
ROM; the connected AOSP 14 emulator does not have the hook loaded.

## 0.1.18 motion, quick switch and PiP

Protocol 14 adds Shell window-lifecycle notices. Fullscreen icon/window motion now runs
on the Shell Choreographer with the shared native-backed `WindowTrajectory`; it applies
window, wallpaper, HOME and blur in one local transaction without a per-frame launcher
Binder round trip. Launcher math remains the fallback/shared reference. Artwork loads
off Shell and is adopted only while its lease is live. Same-task merges stop the old
clock, adopt Shell's current pose and have only one writer. Commit acknowledgement and
bounded completion recovery remain required. These changes remove work from the frame
path; physical frame pacing has not been measured.

HOME history uses an app-owned transparent full-screen Dialog with public blur-behind,
so desktop/wallpaper can blur without blurring the task cards. On HOME/selection its
window releases touch interception; ending history restores the panel and removes the
window. Hardware/OEM blur availability is not guaranteed. Instrumentation verifies flags,
radius, repeated cleanup and panel restoration, not screenshot-level blur quality.
Native and Java gesture policy distinguish slow holds/subpixel jitter from fast HOME
flings. Gesture slop/cancellation and reverse-to-app decisions are retained.

Rapid launch preparation and dispatch share an IPC worker; superseded pending attempts
cannot launch or claim a resume. Window launch tickets and live-recents join requests
are bounded separately instead of one request overwriting another. Each arriving window
consumes only its matching request; HOME cannot complete while another admitted launch
is still waiting within its deadline. Platform task callbacks may still arrive in batches
or with changed surface identities; unsupported combinations retain the Shell recovery
path, and complete physical overlap semantics remain unverified.

Quick switch now uses a stable spatial inventory rather than resetting it five seconds
after a launch. MRU changes caused by quick switch do not reorder neighbours. A new task,
manual focus change or explicit reset starts a new inventory; removed tasks are skipped.
The controller waits for the requested foreground task before executing the next queued
direction (queue capped at eight, focus timeout one second); delayed acknowledgements
cannot replay cleared gestures. Fullscreen focused primary-display/user tasks are chosen
from a bounded inventory, ignoring pinned overlays. A saturated/unknown inventory refuses
selection. Horizontal switching is still release-triggered; live two-window tracking and
ROM-specific animation appearance are not established.

PiP-declaring activities bypass Ioncher's ordinary icon/window transition ownership.
The initial vertical gesture defers starting transient recents until release: HOME uses
an ordinary HOME launch, retaining platform auto-enter and legacy user-leave behavior;
holding selects recents. Leaving that overview HOME restores the app/controller before
ordinary HOME dispatch. Pinned windows are not adopted as gesture-owner surfaces.
PiP-compatible launches during live-recents overlap fall back to platform handling.
This is a platform-managed PiP path, not a custom finger-tracked PiP shrink animation.

An Android 14 platform-signed temporary probe loaded production catalogue/controller/
foreground-policy classes and passed real A -> B -> A -> B -> C -> B task switching,
ordinary HOME auto-PiP, HOME selection behind the pinned overlay and fullscreen task
expansion. It did not install LSPosed hooks, replay physical gestures or validate a
recents-controller -> HOME PiP handoff. The latter, rapid PiP entry/exit, video-player
specific behavior, physical device/OEM quirks and Android 15–17 remain unverified.
An earlier probe raced HOME before video resume; another tried expansion during PiP
entry and failed. The successful run waited for resume and used ordinary task resume
after PiP entry. Temporary probe applications were removed afterwards.

At that verification, the NE2213 was disconnected and 0.1.19 was not installed. That
revision also contains the HOME-blur/gesture/window-clock follow-up to 0.1.17.
No system_server hook, TransitionPlayer replacement, SELinux or scheduler change is used.
Update all four payload APKs/module together and reload injected processes.

## 0.1.17 overview and interrupted launches

Protocol 13 adds a separate, bounded app-origin task catalogue and sanitized thumbnail
requests. These entries never contain leashes. Only the live transition inventory
contains surface capabilities; only those tasks enter live motion/frame validation.
The active task is first, with up to 32 unique primary-user/fullscreen tasks. History
selection revalidates membership and resumes through Android's task API after Shell
completion. Snapshot-only tasks can be dismissed; live controller tasks cannot yet be
dismissed from the catalogue. Missing/secure platform snapshots remain blank rather
than being captured afresh. Snapshot-based cards are not additional live app windows.

Overview geometry is directional: older cards retreat left and smaller; newer cards
remain larger, in front and farther right. HOME's whole surface no longer scales the
overview along with the desktop. Desktop-only depth is updated separately and blur stays
in the compositor. The live card crossfades to its sanitized preview after settlement
when available. A missing preview limits mixed live/snapshot occlusion fidelity.
Overview sessions extend the recovery deadline while browsing; gesture/open/close
admission retains its short watchdog. Empty-space/HOME exits are preserved.

Shell-owned HOME progress now updates launcher input routing, so the next workspace tap
is not discarded as an obsolete DRAG-state event. Eligible icon launches can join the
active recents controller through `onTasksAppeared`; each task keeps independent native
motion, artwork and layer ordering. A bounded launch deadline prevents premature HOME
completion while a requested window arrives. Reused tasks retain their pose instead of
creating a duplicate. Catching an opening window supports return to its icon or transfer
of current poses to overview. Unknown targets, changed reused surface identity, capability
loss or failure still finish through Shell. Chains are bounded to eight joined launches;
unsupported paths use the existing drain/platform fallback rather than retaining input.

When a joined task is cancelled HOME, ordinary HOME dispatch follows confirmed Shell
cleanup: the AOSP NEW_TASK recents state may otherwise leave an opening task on top.
End-to-end visibility/input ordering and any intervening flash need physical testing.
Selecting a snapshot-only card still finishes recents before platform resume; that path
is not a live card-to-window morph. Different-app merged animations are not universally
supported. Horizontal quick switch explicitly requests left-entry/right-exit for a
right finger gesture (older task), and the reverse when returning to a newer task.
It is still a release-triggered platform transition, not a two-live-window interactive
horizontal gesture. Whether each ROM honors the custom animation resources is unverified.

Android 14 x86_64 instrumentation covers synthetic motion, task metadata, current-pose
handoff and UI routing, not real LSPosed input -> WMShell ownership or frame pacing.
The NE2213 phone is disconnected; this revision has not been installed/tested on it.
Android 15–17 runtime and OEM behavior remain unverified. No iOS/Trebuchet parity is
claimed. Update all four payload APKs/module together and reload injected processes.

## 0.1.16 configured-provider recovery

Physical Android 14 logs on 0.1.15 show repeated redirect -> five-second timeout ->
stock restore. A live AOSP 14 SystemUI probe reproduced a blocking condition: Launcher3
RecentsActivity leaves a non-auto-create binding record for TouchInteractionService
with `pid=0`, not started and not restarting, after its service process has gone.
The old gate treated every record as a live service and never attempted input proof.

The service gate now distinguishes this dormant record from a running, started or
restarting service. Missing or saturated (256-entry) inventories refuse ownership.
A complete bounded InputDispatcher dump without competing gesture/recents channels
is still required, followed by another service check before acquiring channels.
Timeout diagnostics name the pending initialization/service/input-proof stage.
No stock package, channel or binding is forcibly destroyed to pass these gates.

Four Android regressions cover dormant/live/restarting/unrelated services. The final
0.1.16 code passed three live SystemUI redirect -> initialize -> service/input proof ->
channel creation -> rollback -> reacquire cycles on AOSP 14 x86_64. An earlier diagnostic
probe skipped only the faulty service gate to isolate it; that run is not production
validation. The final run did not bypass it. Subsequent automatic-tick probes remained
keyguard-gated inside instrumented SystemUI despite shell dismissal; they did not
validate automatic lock/unlock recovery. Real gestures, root-overlay watcher churn and
frame pacing remain unverified. The physical phone disconnected before the new build
could be installed;
0.1.16 physical and Android 15–17/OEM behavior remain unverified.

## 0.1.15 recovery and interruption follow-up

Configured-provider attach, initialization and heartbeat failures now retry after
confirmed rollback rather than setting a permanent timeout failure. Unlock rearms the
backoff. Stale connection callbacks are generation-checked; unconfirmed channel cleanup
still blocks input acquisition until SystemUI restarts. The launcher bridge also releases
a stale Android service binding before reconnecting, and listens for USER_PRESENT.

Same-app reopen during a Shell-owned HOME return can reverse the live window without a
second activity launch. This requires one live task, exact component/primary-user match,
unlocked selected HOME and the current authenticated client. A one-use launch claim
excludes the ordinary deadline; another HOME gesture may catch the reopening pose.
The new window animator also adopts Shell's last applied pose on compatible merges.
Protocol 12 rejects old companion APIs. Update every payload and reload SystemUI.

Host/JVM tests cover bounded retry, unlock rearming versus a cleanup block, launch-deadline
arbitration, snapshot adoption and repeated close/reopen curves at 60/90/120 Hz. Android
tests use synthetic targets for repeated Shell reversals/rejected claims and verify a
bound-but-disconnected bridge can release/rebind. These do not prove actual physical
lock/unlock recovery or interrupted SurfaceControl visuals. Different-app launches still
drain recents and are not a complete parallel recents handoff. App-origin history and
interactive two-live-window horizontal switch remain incomplete. Android 15–17 runtime,
OEM behavior and physical frame pacing remain unverified.

## 0.1.14 configured provider and motion baseline

The KernelSU ZIP now includes a system Quickstep service package and mutable recents
configuration overlay. Configured takeover needs only SystemUI scope; Launcher3 scope
is retained for the legacy relay when the system provider is absent. SystemUI verifies
stock input disposal before starting its own channels. The root watcher selects the
overlay only while active ownership heartbeats are fresh. Ordinary HOME remains usable
without root or with takeover disabled.

The provider system mount and config overlay registration were checked on the connected
Android 14 / LineageOS 21 NE2213 during development. KernelSU Next 3.4.0 without a mount
metamodule required post-mount RAM mirrors of product app/overlay directories. These
preserve existing entries, but coexistence with other mount modules, OTA and OEM behavior
need separate validation. The initial health watcher exposed a Service.dump caller-check
crash; it is fixed and covered by repeated real ActivityManager dumps on the emulator.
The final 0.1.14 APK hashes and LSPosed injection path were verified on the physical
Android 14 phone after installation and a second reboot. Real HOME logs from the earlier
0.1.14 hook show Shell-local frames and committed completion, but predate the final
direct-frame/catch/handoff changes. The phone was keyguard-locked after final injection;
those final paths still need an unlocked end-to-end device run.

Overview wire dispatch is instrumented for SDK 34/35/36/37, including int/long/display
widths and modern unbind callback handles. This is contract evidence, not a runtime test
on all four versions. API 37 uses the API 36 contract candidate. Assistant/taskbar/display
callbacks remain incomplete. Configured provider rollback assumes a Launcher3 recovery
component if the boot resource already points to Ioncher; other OEM defaults are unverified.

Motion now has independent task states, compatible merged-transition groups, continuity
on reversal and a single owner for shared depth/blur. Close-to-icon uses quadratic ease-out
with a 260 ms cap; gesture returns use native 140–260 ms timing and bounded directional momentum. Overview
has an overlapping older-on-left stack, snapping, catchable settlement and upward
HOME-history dismissal. Empty-space taps and HOME exit both overview modes. During HOME
return the panel releases touch interception and forwarded overview input can reach the
workspace. New icon launches drain the recents controller before window admission.

The current visual revision uses a 5.2 Hz opening spring bounded to 380 ms, a short icon/content crossfade,
12% HOME retreat and 8.5% wallpaper-wrapper enlargement. Blur-region opacity with a fixed
capped radius replaces per-frame radius changes when the private API exists; the radius
fallback remains for unknown ROMs. No physical frame-time improvement is claimed.
App-origin live overview still has only Shell's live targets and a 15-second timeout;
HOME history is separate. Interactive horizontal two-live-window quick switch is missing.

Host/JVM and A14 emulator tests cover native/fallback parity, rapid retargets, independent
window animation, compositor-ack gating, pager gestures and exactly-once group recovery.
A real WMShell harness connected, but its test SystemUI reported keyguard locked and
correctly refused ownership; this run does not validate production merged transitions.
Physical input pacing, end-to-end merged surface behavior, OEM blur/live wallpapers and
Android 15–17 runtime remain unverified. No iOS smoothness or Trebuchet parity is claimed.

The launch-to-gesture handoff no longer deliberately presents the fullscreen launch
endpoint. It retains Shell-applied geometry and estimates channel velocities before
passing bounded numeric state to live recents. Adoption requires an exact surface match
and the known `TransitionUtil.newTarget` signature. Missing/unknown contracts use the
old platform endpoint/recovery path. Only the Android 14 x86_64 SystemUI contract and
transaction path have been probed; actual LSPosed hook execution of this handoff, complete
WMShell launch/gesture ownership, background continuity and physical frame pacing are
unverified. Android 15–17 and OEM variants remain unverified. No replacement TransitionPlayer,
system_server hook, SELinux modification or scheduler boost is included.

Snapshot quality now uses cached high-resolution platform snapshots and card-sized
immutable shared-memory bitmaps, bounded to 2048px per edge / 2,097,152 pixels. A 32 MiB
LRU limits retained images and only three visible cards bind bitmaps. Missing/small Android
snapshots remain missing/small. No new screenshot capture is requested. Protocol 12 rejects
older companion APKs; update the complete ZIP and reboot injected processes together.

The 0.1.14 change moves live finger/HOME frames into SystemUI's Shell looper and C++
math. Launcher replies are not part of that frame loop. Only RECENTS/CANCEL transfer to
the launcher animator with the current pose. The launcher suppresses competing frames and
invalidates delayed UI setup after Shell finishes. Eligible repeated gestures can catch a
HOME return before its endpoint, using the same input lifetime; late commit/catch ordering
is guarded. Artwork loading runs off Shell and large flying-icon scaling is limited.

Android 14 emulator tests verify local motion without launcher frames, exact overview
handoff, capture of a returning pose, one endpoint acknowledgement, no concurrent launcher
writer and no late overview after main-thread blockage. These tests run the production
motion classes with synthetic targets; they do not verify actual LSPosed input -> WMShell
ownership, OEM scheduling or pixel output. No measured improvement to physical latency,
frame pacing, blur GPU cost or parity with iOS is claimed. App-origin inventory/interactive
two-live-window quick switch remain limited as above. Android 15–17 still need devices.

Local Shell transactions now apply directly on the frame callback instead of copying
arrays and posting another Shell task. Catch requests serialize with frame publication.
Early takeover is session-tagged, so completion of a previous session cannot erase a
successor's pending takeover. Instrumentation covers these ordering cases; physical
frame-time/latency and the visual continuity of the final revision remain unmeasured.

The sections below record earlier behavior and limitations; current installation and
motion differences above supersede their version-specific details.

## Earlier standalone Quickstep in 0.1.11

The separate **Собственный Quickstep** setting requests the new path. It defaults off;
normal HOME and the existing input relay remain available. This is an implemented
experimental input provider, not a complete stock launcher replacement. It supports
only portrait, primary display, the primary current user, gesture navigation, Ioncher
as the selected HOME, and the existing fullscreen-app recents session. A separate HOME
history panel now lists up to 32 eligible primary-user/display fullscreen tasks, with
lazy thumbnails, task selection and dismissal. It holds no Shell transition and closes
on client loss, HOME foreground loss, rollback or a two-minute session limit. Snapshot APIs
never request a fresh capture; protected buffers are rejected and Binder images are
bounded to 480px per edge. Native horizontal direction/release decisions trigger normal
platform task-open transitions, with a five-second order cache for reverse switching.
Interactive two-live-window quick switch and a unified app-origin history flow are still
missing. Neither HOME history task APIs nor these gestures have physical/OEM validation.

The SystemUI-local OverviewProvider validates the runtime interface on APIs 34–37.
It supports the int/long/displayId state signatures. Optimized A14 SystemUI strips
AIDL declarations and uses direct Stub.Proxy casts: that layout retains the stock
Binder and takes overview commands from the SystemUI Recents facade. The ordinary
service remains bound for system callbacks. Ioncher does not replace the OS configured
recents package or make arbitrary third-party launchers privileged. Both LSPosed scopes
(SystemUI and com.android.launcher3) are still needed, but the new monitor's gesture
samples are delivered directly to SystemUI, not through stock's gesture consumer.

StockInputLease checks no stock recents animation is running, blocks recreation,
disposes the monitor/receiver, unregisters the overview consumer and verifies all
three results before acknowledging. Only platform-signed SystemUI may use its control
Binder; only the configured privileged Launcher3 may publish it or acknowledge disposal.
Generations and owner lifetimes prevent replay. The native QuickstepHandoff policy is
now connected through JNI, with registry IDs instead of raw native pointers. Missing
proofs/native loading refuse takeover. Unknown or partial teardown never means success.

SystemUI then creates its own framework InputMonitor and named overview input channel.
It never destroys another channel to make room. Client loss, lockscreen, HOME/user/nav
changes or input failure stop new input, drain the owned Shell session, dispose channels
and only then restore stock. A watchdog with unconfirmed drain/disposal blocks acquisition;
restart SystemUI/reboot may be needed. The stock-side lifetime death handler restores its
channels after SystemUI process death. Multi-display InputMonitorDisplayModel is explicitly
refused; legacy null fields do not count as proof of releasing modern monitors.

On AOSP Android 14 x86_64, a temporary two-process instrumentation probe used real stock
and SystemUI UIDs. It exercised authenticated suspension, direct SystemUI channel creation,
disposal and acknowledged stock restore. InputDispatcher inventory during the active
interval showed only the SystemUI-owned Ioncher Quickstep and normal edge-swipe monitors,
with no stock swipe-up monitor, plus the overview input channel. The policy JNI and
mock lifecycle contracts are separately instrumented. This is not evidence that actual
LSPosed callbacks, input pilfer, overview rendering or physical animation pacing work.
Automatic activation remained gated by instrumentation's keyguard state; the successful
channel probe deliberately tested the lower-level mechanism without claiming that path.
The emulator was rebooted after instrumentation to restore normal SystemUI.

The native library still calculates motion/gesture data rather than drawing all Android
windows. Kotlin/Java retain Choreographer, View, Binder, surface transaction and Shell
completion responsibilities. Host tests do not require an Android SDK. Missing motion
JNI can fall back to Java; the ownership policy instead refuses standalone input.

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
Protocol 8 is incompatible with earlier protocols, including 7; update both APKs and reload injected processes.
The new `interactive_recents_v5` setting defaults on, can be disabled, and ignores older
experiment flags. Ordinary HOME remains functional without the bridge. The default Shell
adapter now owns eligible icon launch/return transitions with bounded tickets, selected-HOME
validation, death/timeout recovery and merge/consume cleanup. It excludes unsupported flags,
keyguard, multiwindow/rotation and cross-user launches. Android 15–17 runtime is unverified.
Wallpaper parallax, compositor HOME depth, disposable wallpaper zoom and compositor blur
are implemented. ROMs which supply no distinct disposable wallpaper target receive platform
wallpaper zoom from a SystemUI-owned window token on its worker. This fallback is
asynchronous and may be restricted/ignored by a ROM or live wallpaper.
Visual quality, live wallpaper behavior, OEM blur availability and physical
frame times remain unverified; an emulator's blur-support property is not pixel validation.
Physical Android 14 testing of 0.1.4 and the initial 0.1.5 monitor-based attempt
FAILED: InputDispatcher showed `[Gesture Monitor] swipe-up` cancelling Ioncher's
competing input monitor before its MOVE/UP delivery. A published target consequently
ended with input-cancel or the watchdog. Successful stock HOME returns were not credited.
The default relay uses Quickstep's own input consumer/monitor. SystemUI authenticates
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
| Custom recents / quick switch | live-target cards; separate bounded HOME history with thumbnails/dismissal; native switch decision | unified app/history flow, interactive two-live-window switch, complete device validation |
| Interactive home gesture | default relay plus opt-in SystemUI input provider | verified channel handoff on A14 emulator; real LSPosed gestures unverified |
| Predictive back | platform default | custom back integration |
| Private Space | no | dedicated SDK 35+ locked-profile UX |

Never treat an Android version number as a sufficient compatibility fingerprint.
Hook discovery cache must include ROM build and APK identity and validate signatures
again on each process start. No ambiguous DexKit candidates are accepted.

## 0.1.9 backdrop and recents corrections

User testing rejected the 0.1.8 result: launch wallpaper/blur disappeared and return/overview
remained rough. Completion callbacks in that revision did not prove visual quality.
The 0.1.9 launch blur layer is unconditional and sits above HOME; platform zoom is restored
when Shell omits wallpaper targets. Recents surface motion has a separate frame looper,
cached UI geometry, coalesced panel updates, and no PackageManager query on gesture start.
Finger tracking follows upward displacement. Stopped releases start from rest, window
launch/return uses the full 420ms curve, and icon artwork starts its crossfade earlier.
Return admission accepts a dock icon outside an inset application content rectangle.

Android 14 emulator compositor samples show launch blur increasing from 10 to 58px,
HOME scales 1.00 -> .93 and wallpaper scales 2.06 -> 1.89. Scripted HOME returned through
16 distinct sampled app positions; blur changed 0..39px and icon opacity included
.003/.390/.835, with the 192x192 icon buffer present. HOME/CANCEL/overview HOME/selected
app completed with fallback=false and no remaining Ioncher layers. These dumps confirm
intermediate state, not physical frame pacing or pixel quality. No phone is connected.
Android 15–17, physical LSPosed gesture arbitration, live wallpaper/OEM blur and thermal
120Hz behavior remain unverified. Full task history/dismissal remains outstanding.

## Earlier 0.1.8 synchronized transition revision

SystemUI applies window transforms, HOME depth, corners, wallpaper parents, blur and
buffered return artwork in one transaction. Finishing waits for its commit callback.
A hidden HOME ViewRoot no longer gates completion or supplies the moving icon. The
160ms fallback preserves recovery; logs distinguish fallback=true from normal completion.
Return targets preserve the actual launch icon within the current published workspace;
press-scale is reset before measuring. Recents destinations freeze on release and only
the selected task expands when leaving overview.

Android 14 x86_64 real-WMShell harness: opening ~455ms and closing ~413ms completed with
fallback=false, as did scripted HOME, CANCEL, overview -> HOME. The test handler registers
directly with Shell; this is not physical LSPosed input/visual QA. Android 15–17, alias
icon artwork, ROMs lacking buffer-layer contracts, live wallpapers and blur quality remain
unverified. Package artwork is used for the moving icon; activity-specific icons may differ.

## Earlier 0.1.7 motion and placement revision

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
