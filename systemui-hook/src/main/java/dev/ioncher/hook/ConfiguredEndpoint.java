package dev.ioncher.hook;

import android.graphics.Region;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.SurfaceControl;

/** Generated-Stub adapters keep AOSP transaction IDs/widths in versioned AIDL sources. */
final class ConfiguredEndpoint {
    interface Events {
        void authenticate();
        void initialized();
        void overview(int action, boolean home);
        void unbind(IBinder reply);
    }
    private ConfiguredEndpoint() {}
    static IBinder create(int sdk, Events events) {
        IBinder endpoint;
        if (sdk == 34) endpoint = new dev.ioncher.hook.quickstep.v34.IOverviewProxy.Stub() {
            @Override public void onActiveNavBarRegionChanges(Region activeRegion) {
                events.authenticate();
            }
            @Override public void onInitialize(Bundle params) {
                events.authenticate();
                if (params == null || params.size() > 64) throw new IllegalArgumentException("Invalid initialization");
                events.initialized();
            }
            @Override public void onOverviewToggle() {
                events.authenticate();
                events.overview(0, false);
            }
            @Override public void onOverviewShown(boolean triggeredFromAltTab) {
                events.authenticate();
                events.overview(1, false);
            }
            @Override public void onOverviewHidden(boolean triggeredFromAltTab, boolean triggeredFromHomeKey) {
                events.authenticate();
                events.overview(2, triggeredFromHomeKey);
            }
            @Override public void onAssistantAvailable(boolean available, boolean longPressHomeEnabled) {
                events.authenticate();
            }
            @Override public void onAssistantVisibilityChanged(float visibility) {
                events.authenticate();
            }
            @Override public void onSystemUiStateChanged(int stateFlags) {
                events.authenticate();
            }
            @Override public void onRotationProposal(int rotation, boolean isValid) {
                events.authenticate();
            }
            @Override public void disable(int displayId, int state1, int state2, boolean animate) {
                events.authenticate();
            }
            @Override public void onSystemBarAttributesChanged(int displayId, int behavior) {
                events.authenticate();
            }
            @Override public void onScreenTurnedOn() {
                events.authenticate();
            }
            @Override public void onNavButtonsDarkIntensityChanged(float darkIntensity) {
                events.authenticate();
            }
            @Override public void onScreenTurningOn() {
                events.authenticate();
            }
            @Override public void onScreenTurningOff() {
                events.authenticate();
            }
            @Override public void enterStageSplitFromRunningApp(boolean leftOrTop) {
                events.authenticate();
            }
            @Override public void onNavigationBarSurface(SurfaceControl surface) {
                events.authenticate();
                if (surface != null) surface.release();
            }
            @Override public void onTaskbarToggled() {
                events.authenticate();
            }
        };
        else if (sdk == 35) endpoint = new dev.ioncher.hook.quickstep.v35.IOverviewProxy.Stub() {
            @Override public void onActiveNavBarRegionChanges(Region activeRegion) {
                events.authenticate();
            }
            @Override public void onInitialize(Bundle params) {
                events.authenticate();
                if (params == null || params.size() > 64) throw new IllegalArgumentException("Invalid initialization");
                events.initialized();
            }
            @Override public void onOverviewToggle() {
                events.authenticate();
                events.overview(0, false);
            }
            @Override public void onOverviewShown(boolean triggeredFromAltTab) {
                events.authenticate();
                events.overview(1, false);
            }
            @Override public void onOverviewHidden(boolean triggeredFromAltTab, boolean triggeredFromHomeKey) {
                events.authenticate();
                events.overview(2, triggeredFromHomeKey);
            }
            @Override public void onAssistantAvailable(boolean available, boolean longPressHomeEnabled) {
                events.authenticate();
            }
            @Override public void onAssistantVisibilityChanged(float visibility) {
                events.authenticate();
            }
            @Override public void onAssistantOverrideInvoked(int invocationType) {
                events.authenticate();
            }
            @Override public void onSystemUiStateChanged(long stateFlags) {
                events.authenticate();
            }
            @Override public void onRotationProposal(int rotation, boolean isValid) {
                events.authenticate();
            }
            @Override public void disable(int displayId, int state1, int state2, boolean animate) {
                events.authenticate();
            }
            @Override public void onSystemBarAttributesChanged(int displayId, int behavior) {
                events.authenticate();
            }
            @Override public void onNavButtonsDarkIntensityChanged(float darkIntensity) {
                events.authenticate();
            }
            @Override public void onNavigationBarLumaSamplingEnabled(int displayId, boolean enable) {
                events.authenticate();
            }
            @Override public void enterStageSplitFromRunningApp(boolean leftOrTop) {
                events.authenticate();
            }
            @Override public void onTaskbarToggled() {
                events.authenticate();
            }
        };
        else if (sdk == 36 || sdk == 37) endpoint = new dev.ioncher.hook.quickstep.v36.ILauncherProxy.Stub() {
            @Override public void onActiveNavBarRegionChanges(Region activeRegion) {
                events.authenticate();
            }
            @Override public void onInitialize(Bundle params) {
                events.authenticate();
                if (params == null || params.size() > 64) throw new IllegalArgumentException("Invalid initialization");
                events.initialized();
            }
            @Override public void onOverviewToggle() {
                events.authenticate();
                events.overview(0, false);
            }
            @Override public void onOverviewShown(boolean triggeredFromAltTab) {
                events.authenticate();
                events.overview(1, false);
            }
            @Override public void onOverviewHidden(boolean triggeredFromAltTab, boolean triggeredFromHomeKey) {
                events.authenticate();
                events.overview(2, triggeredFromHomeKey);
            }
            @Override public void onAssistantAvailable(boolean available, boolean longPressHomeEnabled) {
                events.authenticate();
            }
            @Override public void onAssistantVisibilityChanged(float visibility) {
                events.authenticate();
            }
            @Override public void onAssistantOverrideInvoked(int invocationType) {
                events.authenticate();
            }
            @Override public void onSystemUiStateChanged(long stateFlags, int displayId) {
                events.authenticate();
            }
            @Override public void onRotationProposal(int rotation, boolean isValid) {
                events.authenticate();
            }
            @Override public void disable(int displayId, int state1, int state2, boolean animate) {
                events.authenticate();
            }
            @Override public void onSystemBarAttributesChanged(int displayId, int behavior) {
                events.authenticate();
            }
            @Override public void onTransitionModeUpdated(int barMode, boolean checkBarModes) {
                events.authenticate();
            }
            @Override public void onNavButtonsDarkIntensityChanged(float darkIntensity) {
                events.authenticate();
            }
            @Override public void onNavigationBarLumaSamplingEnabled(int displayId, boolean enable) {
                events.authenticate();
            }
            @Override public void enterStageSplitFromRunningApp(int displayId, boolean leftOrTop) {
                events.authenticate();
            }
            @Override public void onTaskbarToggled() {
                events.authenticate();
            }
            @Override public void updateWallpaperVisibility(int displayId, boolean visible) {
                events.authenticate();
            }
            @Override public void checkNavBarModes(int displayId) {
                events.authenticate();
            }
            @Override public void finishBarAnimations(int displayId) {
                events.authenticate();
            }
            @Override public void touchAutoDim(int displayid, boolean reset) {
                events.authenticate();
            }
            @Override public void transitionTo(int displayId, int barMode, boolean animate) {
                events.authenticate();
            }
            @Override public void appTransitionPending(boolean pending) {
                events.authenticate();
            }
            @Override public void onUnbind(IBinder reply) {
                events.authenticate();
                if (reply == null) throw new IllegalArgumentException("Missing cleanup acknowledgement");
                events.unbind(reply);
            }
            @Override public void onDisplayAddSystemDecorations(int displayId) {
                events.authenticate();
            }
            @Override public void onDisplayRemoved(int displayId) {
                events.authenticate();
            }
            @Override public void onDisplayRemoveSystemDecorations(int displayId) {
                events.authenticate();
            }
            @Override public void onActionCornerActivated(int action, int displayId) {
                events.authenticate();
            }
        };
        else throw new IllegalArgumentException("Unsupported Quickstep version");
        String external = "com.android.systemui.shared.recents." + (sdk >= 36 ? "ILauncherProxy" : "IOverviewProxy");
        return new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                events.authenticate();
                if (code == INTERFACE_TRANSACTION) {
                    if (reply != null) reply.writeString(external);
                    return true;
                }
                if (code < FIRST_CALL_TRANSACTION || code > FIRST_CALL_TRANSACTION + 64 || data.dataSize() > 131072 ||
                    (flags & FLAG_ONEWAY) == 0) throw new IllegalArgumentException("Invalid provider transaction");
                data.enforceInterface(external);
                Parcel translated = Parcel.obtain();
                try {
                    translated.writeInterfaceToken(endpoint.getInterfaceDescriptor());
                    translated.appendFrom(data, data.dataPosition(), data.dataAvail());
                    return endpoint.transact(code, translated, reply, flags);
                } finally { translated.recycle(); }
            }
        };
    }
}
