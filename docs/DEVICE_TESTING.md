# Device validation and recovery

No physical Android device was connected during development. The current revision
was tested on an AOSP Android 14 x86_64 emulator; an earlier revision was also tested
on Android 16 for startup, JNI/Choreographer and Binder identity.
See [recorded verification](VERIFICATION.md). LSPosed injection remains untested.

1. Keep another working HOME launcher installed. Use a test device, not your only phone.
2. Install the debug launcher with `adb install -r launcher/build/outputs/apk/debug/launcher-debug.apk`.
3. Select Ioncher using Android's HOME role picker (also available in Ioncher settings).
4. Test launching, search, folders, dock persistence, widget consent/configuration,
   rotation, work-profile app badging, TalkBack and process recreation without root.
5. Install `dist/systemui-hook.apk` for LSPosed 1.9.2/legacy Xposed, or
   `dist/systemui-hook-modern.apk` for a modern **API 101+** runtime. Enable it in LSPosed,
   scope **only** `com.android.systemui`, then restart SystemUI/reboot manually.
6. Check `adb logcat -s IoncherHook IoncherBridge` and diagnostics in launcher settings.
   Observe normal transitions. System animations remain stock in the default mode.
7. Exercise home, recents, back, PiP, split screen, keyguard, rotation, app crash,
   launcher force-stop and SystemUI restart. These must retain stock behavior.
8. Measure frame times with Perfetto / FrameTimeline on 60/90/120 Hz devices.
   Compare baseline vs launcher; test sustained thermal load, not only a cold launch.

Recovery: disable the LSPosed module through the manager or the framework's documented
safe mode. If using the ZIP installer, disable/remove `ioncher` in KernelSU.
That ZIP does not enable/disable the LSPosed scope for you. Do not uninstall the only
HOME app; restore the old default HOME before removing Ioncher.

Before enabling the experimental HOME switch on a real device, run tests for merge/consume,
Binder death, stalled client, watchdog, exactly-once finish, unknown signatures and
unsupported transitions. Record ROM fingerprint, APK version/digest, refresh rate
and relevant LSPosed version; never include user data or surface handles.

The optional HOME experiment is under settings → «Экспериментальная анимация HOME».
It only attempts a narrow two-task fullscreen return to an icon on the visible page.
It does not supply interactive navigation gestures or custom recents. Its disposable
animation layer, watchdog, merge/consume hooks and Binder death cleanup require root
device testing before this setting can be recommended for everyday use.
