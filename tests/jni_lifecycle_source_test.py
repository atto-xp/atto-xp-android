#!/usr/bin/env python3
"""Static lifecycle guard admission only; native JNI proof requires SDK/emulator."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JNI = ROOT / "app/src/main/cpp/attoxp_jni.c"
KOTLIN = ROOT / "app/src/main/java/org/attoxp/android/MainActivity.kt"

def check_source(jni, kotlin):
    required_jni = (
        "pthread_mutex_t g_host_ref_mu",
        "jobject host = g_host ? (*env)->NewLocalRef(env, g_host) : NULL;",
        "pthread_mutex_lock(&g_host_ref_mu);",
        "pthread_mutex_unlock(&g_host_ref_mu);",
        "(*env)->DeleteLocalRef(env, host);",
        "static void drop_host(JNIEnv *env)",
        "if (created != AXP_UI_OK) {",
        "if (started != AXP_UI_OK) {",
        "drop_host(env);",
        "g_app = NULL;",
    )
    required_kotlin = (
        "val hadSession = started",
        "started = false",
        "handler.removeCallbacksAndMessages(null)",
        "if (hadSession) AttoXPNative.stop()",
        "if (started) AttoXPNative.drain()",
        "if (!started) return",
    )
    for part in required_jni:
        if part not in jni:
            raise ValueError("JNI lifecycle guard absent: " + part)
    for part in required_kotlin:
        if part not in kotlin:
            raise ValueError("Android deferred callback fence absent: " + part)
    # Branch-specific guard: generic occurrence checks can be fooled by a
    # drop_host() elsewhere while the actual failed-create branch leaks refs.
    failure_blocks = {
        "app-create cleanup": """  if (created != AXP_UI_OK) {
    drop_host(env);
    return created;
  }""",
        "guest-init cleanup": """    axp_app_close(app);
    axp_app_destroy(app);
    g_app = NULL;
    drop_host(env);
  }
  return started;""",
    }
    for name, block in failure_blocks.items():
        if block not in jni:
            raise ValueError("JNI failure-path cleanup absent: " + name)
    if "(*env)->CallVoidMethod(env, g_host, g_post_drain);" in jni:
        raise ValueError("unsafe global host reference use")
    return True

class Tests(unittest.TestCase):
    def test_production_adapter_guards_present(self):
        self.assertTrue(check_source(JNI.read_text(), KOTLIN.read_text()))

    def test_stress_fixture_enqueues_and_retires_before_handler_delivery(self):
        source = KOTLIN.read_text()
        self.assertIn('intent.getBooleanExtra("axp_lifecycle_stress", false)', source)
        self.assertIn('repeat(128) { postDrain() }', source)
        self.assertIn('ATTOXP_ANDROID_ACTIVITY_TEARDOWN_CONFIRMED', source)

    def test_source_mutation_removing_local_ref_guard_is_rejected(self):
        original = JNI.read_text()
        bad = original.replace(
            "jobject host = g_host ? (*env)->NewLocalRef(env, g_host) : NULL;",
            "jobject host = g_host;")
        self.assertNotEqual(bad, original)
        with self.assertRaisesRegex(ValueError, "JNI lifecycle guard absent"):
            check_source(bad, KOTLIN.read_text())
        print("ATTOXP_JNI_HOST_REF_MUTANT_CAUGHT")

    def test_source_mutation_removing_start_failure_global_cleanup(self):
        original = JNI.read_text()
        section = """  if (created != AXP_UI_OK) {
    drop_host(env);
    return created;
  }"""
        self.assertEqual(original.count(section), 1)
        modified = original.replace(section,
            "  if (created != AXP_UI_OK) { return created; }")
        # Verify the exact lifecycle block, not just a floating string from
        # an unrelated success or error path.
        self.assertNotIn(section, modified)
        with self.assertRaisesRegex(ValueError, "app-create cleanup"):
            check_source(modified, KOTLIN.read_text())
        print("ATTOXP_JNI_FAILED_CREATE_REF_CLEANUP_MUTANT_CAUGHT")

    def test_source_mutation_removing_failed_init_app_cleanup(self):
        original = JNI.read_text()
        needle = """    axp_app_close(app);
    axp_app_destroy(app);
    g_app = NULL;
    drop_host(env);
  }
  return started;"""
        self.assertEqual(original.count(needle), 1)
        bad = original.replace(needle,
            "    g_app = NULL;\n  }\n  return started;")
        with self.assertRaisesRegex(ValueError, "guest-init cleanup"):
            check_source(bad, KOTLIN.read_text())
        print("ATTOXP_JNI_FAILED_INIT_CLEANUP_MUTANT_CAUGHT")

    def test_source_mutation_removing_pending_handler_cancellation(self):
        original = KOTLIN.read_text()
        self.assertIn("handler.removeCallbacksAndMessages(null)", original)
        weakened = original.replace("handler.removeCallbacksAndMessages(null)", "")
        with self.assertRaisesRegex(ValueError, "deferred callback fence absent"):
            check_source(JNI.read_text(), weakened)
        print("ATTOXP_ANDROID_PENDING_CALLBACK_MUTANT_CAUGHT")

    def test_source_mutation_removing_handler_lifecycle_fence_is_rejected(self):
        original = KOTLIN.read_text()
        bad = original.replace("if (started) AttoXPNative.drain()",
                               "AttoXPNative.drain()")
        self.assertNotEqual(bad, original)
        with self.assertRaisesRegex(ValueError, "deferred callback fence absent"):
            check_source(JNI.read_text(), bad)
        print("ATTOXP_ANDROID_DRAIN_AFTER_DESTROY_MUTANT_CAUGHT")

if __name__ == "__main__":
    unittest.main(verbosity=2)
