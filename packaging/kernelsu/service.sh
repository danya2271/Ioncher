#!/system/bin/sh
MODDIR=${0%/*}
LOG="$MODDIR/install.log"
attempt=0
while [ "$(getprop sys.boot_completed)" != "1" ]; do
    attempt=$((attempt + 1))
    [ "$attempt" -lt 120 ] || exit 1
    sleep 2
done

# Each payload is installed once per hash. pm failure remains retryable next boot.
for name in launcher systemui-hook; do
    apk="$MODDIR/apks/$name.apk"
    expected=$(sha256sum "$apk") || exit 1
    expected=${expected%% *}
    stamp="$MODDIR/$name.installed"
    installed=""
    [ ! -f "$stamp" ] || installed=$(cat "$stamp")
    [ "$installed" != "$expected" ] || continue
    result=$(pm install -r "$apk" 2>&1)
    code=$?
    printf '%s: %s\n' "$name" "$result" >> "$LOG"
    if [ "$code" -eq 0 ] && [ "$result" = "Success" ]; then
        printf '%s\n' "$expected" > "$stamp"
    else
        printf '%s\n' 'Install failed; inspect package signature/version. No package was uninstalled.' >> "$LOG"
    fi
done

# Overlay remains disabled until the injected provider confirms actual input ownership.
# This watcher also removes persisted selection after process/module failure. Never disable
# or uninstall a stock launcher. A SystemUI restart re-reads the restored framework resource.
overlay=dev.ioncher.quickstep.config
was_enabled=false
case "$(cmd overlay list --user 0 android 2>/dev/null)" in
    *"[x] $overlay"*) was_enabled=true ;;
esac
if "$was_enabled"; then
    if cmd overlay disable --user 0 "$overlay" >> "$LOG" 2>&1; then
        pid=$(pidof com.android.systemui)
        [ -z "$pid" ] || kill "$pid"
    fi
fi
selected=false
while [ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ]; do
    status=$(dumpsys activity service dev.ioncher.quickstep/.ProviderControlService 2>/dev/null)
    case "$status" in
        *"IoncherConfiguredProvider active=true"*)
            if ! "$selected"; then
                if cmd overlay enable --user 0 "$overlay" >> "$LOG" 2>&1; then selected=true; fi
            fi ;;
        *)
            if "$selected"; then
                if cmd overlay disable --user 0 "$overlay" >> "$LOG" 2>&1; then
                    selected=false
                    case "$status" in
                        *"IoncherConfiguredProvider attached=true"*) ;;
                        *) pid=$(pidof com.android.systemui); [ -z "$pid" ] || kill "$pid" ;;
                    esac
                fi
            fi ;;
    esac
    sleep 3
done
cmd overlay disable --user 0 "$overlay" >> "$LOG" 2>&1
