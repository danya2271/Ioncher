import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("device_tests",
    Path(__file__).resolve().parents[1] / "run_device_tests.py")
device_tests = importlib.util.module_from_spec(spec)
spec.loader.exec_module(device_tests)


class DeviceResultTest(unittest.TestCase):
    def test_success_requires_junit_and_instrumentation_completion(self):
        self.assertTrue(device_tests.successful(
            "INSTRUMENTATION_RESULT: stream=\nOK (17 tests)\n\nINSTRUMENTATION_CODE: -1\n"))
        self.assertTrue(device_tests.successful("OK (1 test)\nINSTRUMENTATION_CODE: -1\n"))
        self.assertFalse(device_tests.successful("OK (17 tests)\nINSTRUMENTATION_CODE: 0\n"))
        self.assertFalse(device_tests.successful("INSTRUMENTATION_CODE: -1\n"))

    def test_failures_cannot_be_reported_as_success(self):
        for output in (
            "FAILURES!!!\nTests run: 17, Failures: 1\nINSTRUMENTATION_CODE: -1\n",
            "INSTRUMENTATION_FAILED: Process crashed.\n",
            "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\nINSTRUMENTATION_CODE: 0\n",
            "OK (17 tests)\nINSTRUMENTATION_ABORTED: interrupted\nINSTRUMENTATION_CODE: -1\n",
        ):
            self.assertFalse(device_tests.successful(output))
