"""Exercise real customize.sh gates with a stubbed KernelSU install environment."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = r'''
ui_print() { printf '%s\n' "$*"; }
abort() { printf 'ABORT: %s\n' "$*"; exit 1; }
getprop() {
    case "$1" in
        ro.build.version.sdk) printf '%s' "$TEST_SDK" ;;
        ro.product.cpu.abi) printf '%s' "$TEST_ABI" ;;
        ro.build.version.release) printf '%s' "$TEST_RELEASE" ;;
    esac
}
set_perm_recursive() { :; }
set_perm() { :; }
. "$TEST_INSTALLER"
'''


class InstallerCompatibilityTest(unittest.TestCase):
    def install(self, sdk, abi="arm64-v8a", missing=None):
        with tempfile.TemporaryDirectory() as directory:
            module = Path(directory)
            (module / "apks").mkdir()
            for name in ("launcher.apk", "systemui-hook.apk"):
                if name != missing:
                    (module / "apks" / name).touch()
            provider = module / "system/product/app/IoncherQuickstep/IoncherQuickstep.apk"
            provider.parent.mkdir(parents=True)
            provider.touch()
            overlay = module / "system/product/overlay/IoncherQuickstepConfig.apk"
            overlay.parent.mkdir(parents=True)
            overlay.touch()
            env = dict(os.environ, TEST_SDK=str(sdk), TEST_ABI=abi, TEST_RELEASE="test",
                       MODPATH=directory, TEST_INSTALLER=str(ROOT / "packaging/kernelsu/customize.sh"))
            result = subprocess.run(["sh", "-c", SCRIPT], env=env, text=True, capture_output=True)
            mounted = (module / "skip_mount").exists()
            return result, mounted

    def test_supported_sdk_and_abis(self):
        for sdk in range(34, 38):
            for abi in ("arm64-v8a", "x86_64"):
                with self.subTest(sdk=sdk, abi=abi):
                    result, skip_mount = self.install(sdk, abi)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
                    self.assertIn(f"SDK {sdk}, ABI {abi}", result.stdout)
                    self.assertIn("scope com.android.systemui; Launcher3 scope is only for the legacy relay", result.stdout)
                    self.assertNotIn("scope ONLY", result.stdout)
                    self.assertFalse(skip_mount)

    def test_unsupported_sdk_reports_actual_value(self):
        for sdk in (33, 38):
            with self.subTest(sdk=sdk):
                result, skip_mount = self.install(sdk)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(f"API 34-37); detected SDK {sdk}", result.stdout)
                self.assertFalse(skip_mount)

    def test_invalid_sdk(self):
        for sdk in ("", "unknown", "34.0"):
            with self.subTest(sdk=sdk):
                result, _ = self.install(sdk)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("Cannot determine Android SDK", result.stdout)

    def test_unsupported_abi(self):
        result, _ = self.install(34, "armeabi-v7a")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Unsupported ABI: armeabi-v7a", result.stdout)

    def test_missing_apk(self):
        result, _ = self.install(34, missing="systemui-hook.apk")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Missing systemui-hook.apk", result.stdout)


if __name__ == "__main__":
    unittest.main()
