# Ioncher KernelSU installer

This optional module installs the two companion APKs through PackageManager after
boot. It does not modify `/system`, inject code, enable LSPosed, select HOME or change
SELinux policy. Requires a separately installed LSPosed with the legacy Xposed API
(minimum 82; LSPosed 1.9.2 API compatible) and its compatible injection runtime.
Launcher and hook APKs must have the same signer. Rooted-device hook testing remains
outstanding; API compatibility does not guarantee runtime/ROM compatibility.

Build everything with `./build.sh` from the repository root.
Install `dist/Ioncher-0.1.4-dev-kernelsu.zip` through KernelSU, reboot, check
`/data/adb/modules/ioncher/install.log`, then select HOME and configure LSPosed scope
manually. PackageManager refuses an update signed with another key; the installer
records the failure instead of deleting user data.

Version 0.1.4-dev accepts Android 14–17 / API 34–37. Both APKs require API 34.
The installer reports the detected Android release, SDK and ABI before checking
compatibility. Older ZIPs reject Android 14 before installing either APK.
The ZIP contains `systemui-hook.apk` (legacy); the separate
`dist/systemui-hook-modern.apk` is for modern libxposed API 101+ and is not installed
by this ZIP. Both variants have the same package ID, so choose one.

Removing this module stops installation attempts; installed APKs remain for manual
uninstall after restoring another HOME. Disabling this module does not disable
already installed LSPosed hooks: use the LSPosed manager for that.

The ZIP includes development/debug-signed APKs. Do not publish them as a stable
release or replace a user's installed launcher automatically.
