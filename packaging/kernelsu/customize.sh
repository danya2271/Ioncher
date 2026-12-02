#!/system/bin/sh
# KernelSU sources this script with MODPATH and installer helpers defined.
# shellcheck disable=SC2034,SC2154
SKIPMOUNT=true
ui_print "Ioncher: development build, observation by default"
api=$(getprop ro.build.version.sdk)
[ "$api" -ge 35 ] && [ "$api" -le 37 ] || abort "Requires Android 15, 16 or 17 (API 35-37)"
abi=$(getprop ro.product.cpu.abi)
case "$abi" in arm64-v8a|x86_64) ;; *) abort "Unsupported ABI: $abi" ;; esac
[ -f "$MODPATH/apks/launcher.apk" ] || abort "Missing launcher.apk"
[ -f "$MODPATH/apks/systemui-hook.apk" ] || abort "Missing systemui-hook.apk"
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
touch "$MODPATH/skip_mount"
ui_print "APKs will install after boot; existing signature mismatch will be reported."
ui_print "Select Ioncher as HOME manually. Enable SystemUI bridge in API 101+ LSPosed."
ui_print "This ZIP does not install LSPosed or a Zygisk runtime."
