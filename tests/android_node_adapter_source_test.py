#!/usr/bin/env python3
"""Only source-shape evidence; Android SDK/emulator execution is separate."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
ACTIVITY = ROOT / "app/src/main/java/org/attoxp/android/MainActivity.kt"

def check_source(activity: str) -> None:
    create = activity.split("fun createNode(", 1)[1].split("fun setText(", 1)[0]
    set_text = activity.split("fun setText(", 1)[1].split("fun removeNode(", 1)[0]
    remove = activity.split("fun removeNode(", 1)[1].split("fun quarantined(", 1)[0]
    gate = "AttoXPNodeAdmission.validCreate(id, parent, views.size, views.getOrNull(id) != null)"
    parent_gate = "(views[parent] as? LinearLayout ?: return UI_UNSUPPORTED)"
    publish = "views[id] = view"
    attach = "container!!.addView(view, params)"
    required = (
        (gate in create, "create integer and duplicate gate"),
        (parent_gate in create, "parent class before create"),
        (publish in create and attach in create and create.index(publish) > create.index(attach),
         "publish only after attachment"),
        ("AttoXPNodeAdmission.validId(id, views.size)" in set_text, "setText index fence"),
        ("AttoXPNodeAdmission.validId(id, views.size)" in remove, "removeNode index fence"),
    )
    for passed, reason in required:
        if not passed:
            raise ValueError("missing JNI node mutation guard: " + reason)

class SourceTests(unittest.TestCase):
    def test_real_production_guards(self):
        check_source(ACTIVITY.read_text())

    def test_removed_create_admission_rejected(self):
        original = ACTIVITY.read_text()
        needle = "AttoXPNodeAdmission.validCreate(id, parent, views.size, views.getOrNull(id) != null)"
        self.assertEqual(original.count(needle), 1)
        with self.assertRaisesRegex(ValueError, "create integer"):
            check_source(original.replace(needle, "true"))
        print("ATTOXP_ANDROID_NODE_CREATE_GUARD_MUTANT_CAUGHT")

    def test_early_publication_rejected(self):
        original = ACTIVITY.read_text()
        create = original.split("fun createNode(", 1)[1].split("fun setText(", 1)[0]
        needle = "        views[id] = view\n        return UI_OK"
        self.assertIn(needle, create)
        mutant = original.replace(needle, "        return UI_OK", 1)
        mutant = mutant.replace("        val string = String(text, Charsets.UTF_8)",
                                "        views[id] = TextView(this)\n        val string = String(text, Charsets.UTF_8)", 1)
        with self.assertRaisesRegex(ValueError, "publish only after attachment"):
            check_source(mutant)
        print("ATTOXP_ANDROID_NODE_PARTIAL_PUBLICATION_MUTANT_CAUGHT")

    def test_missing_settext_and_remove_bounds_rejected(self):
        original = ACTIVITY.read_text()
        guard = "if (!AttoXPNodeAdmission.validId(id, views.size)) return UI_UNSUPPORTED"
        self.assertEqual(original.count(guard), 2)
        for occurrence in (1, 2):
            # Both methods need their own guard; a floating guard elsewhere
            # cannot establish per-method authority.
            index = original.find(guard) if occurrence == 1 else original.rfind(guard)
            mutant = original[:index] + original[index + len(guard):]
            with self.assertRaisesRegex(ValueError, "index fence"):
                check_source(mutant)
        print("ATTOXP_ANDROID_NODE_INDEX_GUARD_MUTANT_CAUGHT")

if __name__ == "__main__":
    unittest.main(verbosity=2)
