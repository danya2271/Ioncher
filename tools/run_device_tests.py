#!/usr/bin/env python3
"""Install/update instrumentation without Gradle uninstalling the selected HOME."""
from pathlib import Path
import argparse
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
SUITES = (
    ("launcher", "launcher/build/outputs/apk/debug/launcher-debug.apk",
     "launcher/build/outputs/apk/androidTest/debug/launcher-debug-androidTest.apk",
     "dev.ioncher.launcher.test/androidx.test.runner.AndroidJUnitRunner"),
    ("systemui-hook", "systemui-hook/build/outputs/apk/legacy/debug/systemui-hook-legacy-debug.apk",
     "systemui-hook/build/outputs/apk/androidTest/legacy/debug/systemui-hook-legacy-debug-androidTest.apk",
     "dev.ioncher.hook.test/androidx.test.runner.AndroidJUnitRunner"),
    ("quickstep-provider", "quickstep-provider/build/outputs/apk/debug/quickstep-provider-debug.apk",
     "quickstep-provider/build/outputs/apk/androidTest/debug/quickstep-provider-debug-androidTest.apk",
     "dev.ioncher.quickstep.test/androidx.test.runner.AndroidJUnitRunner"),
)


def successful(output):
    """adb/am can return exit zero even when the instrumentation failed."""
    return (re.search(r"^OK \(\d+ tests?\)\s*$", output, re.MULTILINE) is not None
            and re.search(r"^INSTRUMENTATION_CODE: -1\s*$", output, re.MULTILINE) is not None
            and not re.search(r"^INSTRUMENTATION_(?:FAILED|ABORTED)|^FAILURES!!!", output, re.MULTILINE))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", required=True)
    options = parser.parse_args()
    # adb respects ANDROID_SERIAL; ambiguity/disconnection is an error.
    subprocess.run([options.adb, "get-state"], check=True, timeout=15)
    logs = ROOT / "out/device-tests"
    logs.mkdir(parents=True, exist_ok=True)
    for name, apk, test_apk, runner in SUITES:
        for path in (apk, test_apk):
            subprocess.run([options.adb, "install", "-r", str(ROOT / path)], check=True, timeout=90)
        result = subprocess.run([options.adb, "shell", "am", "instrument", "-w", "-r", runner],
                                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                timeout=300, check=True)
        (logs / f"{name}.log").write_text(result.stdout)
        print(result.stdout, end="", flush=True)
        if not successful(result.stdout):
            raise SystemExit(f"{name}: instrumentation did not report successful completion")


if __name__ == "__main__":
    main()
