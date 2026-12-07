#!/system/bin/sh
# KernelSU Next can have no mount metamodule. Add only the two provider payloads,
# preserving existing app/overlay entries as read-only bind mounts in a RAM mirror.
MODDIR=${0%/*}
LOG="$MODDIR/mount.log"
exec >> "$LOG" 2>&1
set -eu
[ ! -f "$MODDIR/disable" ] && [ ! -f "$MODDIR/remove" ] || exit 0
if [ -f /product/app/IoncherQuickstep/IoncherQuickstep.apk ] &&
    [ -f /product/overlay/IoncherQuickstepConfig.apk ]; then
    printf '%s\n' 'System payload already mounted by the module runtime.'
    exit 0
fi
busybox=/data/adb/ksu/bin/busybox
[ -x "$busybox" ] || { printf '%s\n' 'KernelSU busybox absent; provider not mounted.'; exit 1; }
payload="$MODDIR/system/product"
[ ! -d "$MODDIR/product" ] || payload="$MODDIR/product"
[ -f "$payload/app/IoncherQuickstep/IoncherQuickstep.apk" ] || exit 1
[ -f "$payload/overlay/IoncherQuickstepConfig.apk" ] || exit 1
stage=/dev/ioncher-quickstep
mkdir -p "$stage"
"$busybox" mount -t tmpfs -o mode=0755,size=32m tmpfs "$stage"
chcon u:object_r:system_file:s0 "$stage"
mirror() {
    target=$1
    tree=$2
    mkdir -p "$tree"
    chcon u:object_r:system_file:s0 "$tree"
    for source in "$target"/* "$target"/.[!.]* "$target"/..?*; do
        [ -e "$source" ] || [ -L "$source" ] || continue
        entry="$tree/${source##*/}"
        if [ -L "$source" ]; then
            cp -P "$source" "$entry"
        elif [ -d "$source" ]; then
            mkdir "$entry"
            "$busybox" mount -o bind,ro "$source" "$entry"
        else
            touch "$entry"
            "$busybox" mount -o bind,ro "$source" "$entry"
        fi
    done
}
mirror /product/app "$stage/app"
mirror /product/overlay "$stage/overlay"
cp -R "$payload/app/IoncherQuickstep" "$stage/app/"
cp "$payload/overlay/IoncherQuickstepConfig.apk" "$stage/overlay/"
chmod 0755 "$stage/app/IoncherQuickstep"
chmod 0644 "$stage/app/IoncherQuickstep/IoncherQuickstep.apk" "$stage/overlay/IoncherQuickstepConfig.apk"
chcon -R u:object_r:system_file:s0 "$stage/app/IoncherQuickstep"
chcon u:object_r:system_file:s0 "$stage/overlay/IoncherQuickstepConfig.apk"
"$busybox" mount --rbind "$stage/app" /product/app
if ! "$busybox" mount --rbind "$stage/overlay" /product/overlay; then
    "$busybox" umount -R /product/app
    printf '%s\n' 'Configuration mount failed; application mirror rolled back.'
    exit 1
fi
printf '%s\n' 'Mounted configured Quickstep payload; original product entries preserved.'
