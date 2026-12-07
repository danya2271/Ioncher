# Ioncher KernelSU development module

Version 0.1.12-dev, protocol 9. Build with `./build.sh`; install
`dist/Ioncher-0.1.12-dev-kernelsu.zip` and reboot. All companion packages must match.

The module mounts a system Quickstep package under `/product/app` and a mutable
framework config overlay under `/product/overlay`. KernelSU Next without a mount
metamodule uses a post-mount RAM mirror preserving existing entries. This was checked
on LineageOS 21 / Android 14; OEM, OTA and mount-module coexistence remain unverified.
No SELinux policy, scheduler or system_server patch is included.

After boot the module updates launcher and legacy hook through PackageManager once
per payload hash. It never uninstalls packages to resolve signature mismatches. Logs:
`/data/adb/modules/ioncher/install.log` and `mount.log`.

Select Ioncher as HOME, enable the bridge with SystemUI scope in LSPosed and opt into
Собственный Quickstep in launcher settings. The system provider replaces the active
Quickstep binding after verified input disposal. Launcher3 scope is needed only for the
legacy relay path. The watcher enables the config overlay only with fresh active input
ownership and disables it on loss. It may restart SystemUI after endpoint loss to reload
the original config. The health-dump crash from the initial development payload is fixed.

The ZIP installs the Xposed API 82 legacy hook for compatible runtimes such as LSPosed
1.9.2. It does not install/configure LSPosed or Zygisk. The separate modern hook requires
libxposed API 101+. Zygisk version numbers are unrelated. Android SDK 34–37 and
arm64-v8a/x86_64 are accepted; accepting an SDK is not proof of runtime compatibility.

Disabling/removing the module removes its system payload on reboot and stops the watcher;
launcher/hook updates remain installed. Disable the LSPosed hook separately if desired.
Restore the previous HOME before uninstalling Ioncher. These are development-signed
artifacts; full stock-provider parity and physical smoothness remain unverified.
