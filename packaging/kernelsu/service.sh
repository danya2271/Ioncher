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
