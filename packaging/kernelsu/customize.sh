#!/system/bin/sh
# KernelSU sources this script with MODPATH and installer helpers defined.
# shellcheck disable=SC2034,SC2154
SKIPMOUNT=false
ui_print "Ioncher: development build; configured Quickstep is opt-in"
api=$(getprop ro.build.version.sdk)
abi=$(getprop ro.product.cpu.abi)
release=$(getprop ro.build.version.release)
ui_print "Detected Android ${release:-unknown}, SDK ${api:-unknown}, ABI ${abi:-unknown}"
case "$api" in ''|*[!0-9]*) abort "Cannot determine Android SDK: '$api'" ;; esac
[ "$api" -ge 34 ] && [ "$api" -le 37 ] || abort "Requires Android 14-17 (API 34-37); detected SDK $api"
case "$abi" in arm64-v8a|x86_64) ;; *) abort "Unsupported ABI: $abi" ;; esac
[ -f "$MODPATH/apks/launcher.apk" ] || abort "Missing launcher.apk"
[ -f "$MODPATH/apks/systemui-hook.apk" ] || abort "Missing systemui-hook.apk"
[ -f "$MODPATH/system/product/app/IoncherQuickstep/IoncherQuickstep.apk" ] || abort "Missing system Quickstep provider"
[ -f "$MODPATH/system/product/overlay/IoncherQuickstepConfig.apk" ] || abort "Missing Quickstep configuration"
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/post-mount.sh" 0 0 0755
ui_print "APKs will install after boot; existing signature mismatch will be reported."
ui_print "Select Ioncher as HOME manually. Enable the legacy bridge in LSPosed (API 82+)."
ui_print "Configured provider requires scope com.android.systemui; Launcher3 scope is only for the legacy relay."
ui_print "System mounting support is required. Unknown contracts keep stock navigation."
ui_print "This ZIP does not install LSPosed or a Zygisk runtime."
