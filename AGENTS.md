# Ioncher

- Preserve the normal HOME launcher when the root bridge is absent.
- Never hook `system_server`, replace TransitionPlayer, change SELinux policy, or
  override CPU/GPU scheduling without an explicit, separately reviewed device patch.
- SystemUI hooks must fail open to the original WMShell implementation. Never call
  the original method twice, swallow its exceptions, or claim a transition without
  a connected client and an installed completion/watchdog path.
- Binder entry points must validate caller identity and bound all inputs. Parcelable
  surface handles are capabilities: do not log, persist, or distribute them.
- Keep framework-private reflection in `systemui-hook`, not the launcher UI.
- Native physics must build and test on the host without an Android SDK.
- Before committing, run the relevant native tests, Android build/tests/lint and
  packaging checks. Do not include local SDK paths, signing keys, or generated APKs.
- Record unverified Android/OEM behavior in `docs/COMPATIBILITY.md`.
- Do not claim Trebuchet feature parity or universal gesture support before device
  tests. Do not delegate work unless the user explicitly requests agents.
