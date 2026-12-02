# Ioncher KernelSU installer

This optional module installs the two companion APKs through PackageManager after
boot. It does not modify `/system`, inject code, enable LSPosed, select HOME or change
SELinux policy. Requires a separately installed modern LSPosed (API 101+) and its
compatible injection runtime. Launcher and hook APKs must have the same signer.

Build with `python3 tools/package_module.py` after building both debug APKs.
Install `dist/Ioncher-0.1.0-dev-kernelsu.zip` through KernelSU, reboot, check
`/data/adb/modules/ioncher/install.log`, then select HOME and configure LSPosed scope
manually. PackageManager refuses an update signed with another key; the installer
records the failure instead of deleting user data.

Removing this module stops installation attempts; installed APKs remain for manual
uninstall after restoring another HOME. Disabling this module does not disable
already installed LSPosed hooks: use the LSPosed manager for that.

The ZIP includes development/debug-signed APKs. Do not publish them as a stable
release or replace a user's installed launcher automatically.
