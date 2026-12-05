#!/usr/bin/env python3
"""Host-only Android emulator workflow correctness and negative mutations.

This source-policy check cannot replace a booted emulator or JNI stress run.
"""
from pathlib import Path
import unittest

WORKFLOW = Path(__file__).resolve().parents[1] / ".github/workflows/emulator-smoke.yml"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def ordered(text: str, *parts: str) -> bool:
    index = 0
    for part in parts:
        index = text.find(part, index)
        if index < 0:
            return False
        index += len(part)
    return True


def verify_stress_workflow(text: str) -> None:
    require("Execute twelve Android activity native-JNI stop" in text,
            "native JNI teardown stress job not found")
    block = text.split("Execute twelve Android activity native-JNI stop", 1)[1].split(
        "      - uses: actions/upload-artifact@", 1)[0]
    require(ordered(block,
                    '"$adb" logcat -c',
                    "for i in $(seq 1 12); do",
                    '"$adb" shell am force-stop org.attoxp.android.app',
                    '"$adb" shell am start -W -n "$pkg" --ez axp_lifecycle_stress true',
                    "found=0",
                    "count=",
                    'if [ "$found" -ne 1 ]; then',
                    'exit 1',
                    'logs="$("$adb" logcat -d)"',
                    "FATAL EXCEPTION|JNI DETECTED ERROR IN APPLICATION|Fatal signal",
                    "ATTOXP_ANDROID_JNI_12_DESTROY_CYCLES_NATIVE_EMULATOR_PASS"),
            "cold-start admission, per-cycle teardown witness and fatal scan must be ordered")
    require(ordered(block, "capture_logs()", 'logcat -d -b all', 'logcat -d -b crash',
                    "for i in $(seq 1 12); do", "capture_logs\n",
                    "Android lifecycle fatal log during cycle"),
            "must retain per-cycle crash context and reject fatal logs")
    require(block.count("FATAL EXCEPTION|JNI DETECTED ERROR IN APPLICATION|Fatal signal") == 2,
            "both per-cycle and final fatal scans must remain")
    require(".build/android/lifecycle/*.log" in text, "must archive lifecycle crash logs")
    require('grep -c \'ATTOXP_ANDROID_ACTIVITY_TEARDOWN_CONFIRMED\'' in block,
            "must require the actual Android Activity.onDestroy witness")


class EmulatorLifecycleWorkflowTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.source = WORKFLOW.read_text(encoding="utf-8")

    def test_current_workflow(self) -> None:
        verify_stress_workflow(self.source)

    def test_mutations_fail_closed(self) -> None:
        mutations = [
            ("missing-crash-buffer", self.source.replace("logcat -d -b crash", "logcat -d -s AttoXP", 1)),
            ("missing-lifecycle-artifact", self.source.replace(".build/android/lifecycle/*.log", ".build/unrelated.log", 1)),
            ("missing-cold-start", self.source.replace(
                '"$adb" shell am force-stop org.attoxp.android.app',
                'echo "no cold start"', 1)),
            ("cold-start-after-launch", self.source.replace(
                '"$adb" shell am force-stop org.attoxp.android.app\n'
                '            "$adb" shell am start -W -n "$pkg" --ez axp_lifecycle_stress true >/dev/null',
                '"$adb" shell am start -W -n "$pkg" --ez axp_lifecycle_stress true >/dev/null\n'
                '            "$adb" shell am force-stop org.attoxp.android.app', 1)),
            ("two-runs-not-twelve", self.source.replace(
                "for i in $(seq 1 12); do", "for i in $(seq 1 2); do", 1)),
            ("missing-destroy-witness", self.source.replace(
                "ATTOXP_ANDROID_ACTIVITY_TEARDOWN_CONFIRMED",
                "UNRELATED_SHELL_EXIT", 1)),
            ("missing-final-fatal-scan", "UNRELATED_NONFATAL_LOG".join(
                self.source.rsplit("FATAL EXCEPTION|JNI DETECTED ERROR IN APPLICATION|Fatal signal", 1))),
            ("missing-per-cycle-fatal-scan", self.source.replace(
                "FATAL EXCEPTION|JNI DETECTED ERROR IN APPLICATION|Fatal signal",
                "UNRELATED_NONFATAL_LOG", 1)),
        ]
        for name, mutant in mutations:
            with self.subTest(mutant=name):
                self.assertNotEqual(mutant, self.source)
                with self.assertRaises(AssertionError):
                    verify_stress_workflow(mutant)
                print(f"AXP_ANDROID_EMULATOR_STRESS_POLICY_MUTANT_CAUGHT name={name}")


if __name__ == "__main__":
    suite = unittest.defaultTestLoader.loadTestsFromTestCase(EmulatorLifecycleWorkflowTests)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    if not result.wasSuccessful():
        raise SystemExit(1)
    print("AXP_ANDROID_EMULATOR_STRESS_POLICY_SOURCE_PASS")
