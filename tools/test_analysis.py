"""Offline regression checks for the Keycaps SonarQube inventory."""

import importlib.util
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("analysis", ".github/sonar/analysis.py")
analysis = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(analysis)


class ScannerTest(unittest.TestCase):
    def test_targets(self):
        modules = {folder.name: (mc, java) for folder, mc, java in analysis.modules()}
        self.assertEqual(modules["mc26"], ("26.3", "25"))
        for mc in ("1.21.1", "1.21.11", "26.1.2", "26.2", "26.3", "26.4"):
            self.assertEqual(modules["mc" + mc], (mc, "21" if mc.startswith("1.") else "25"))

    def test_scopes(self):
        self.assertTrue(analysis.is_test("tools/test_analysis.py"))
        self.assertFalse(analysis.is_test("tools/masa_gates.py"))
        self.assertFalse(analysis.is_test(".github/sonar/analysis.py"))

    def check_inventory(self, actual, revision="target"):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "previous").write_text("old")
            env = {"GITHUB_SHA": "target", "GITHUB_STEP_SUMMARY": str(root / "summary")}
            with (patch.dict(os.environ, env), patch.object(analysis, "OUTPUT", root),
                  patch.object(analysis, "tracked_files", return_value=["A.java", "tools/test_a.py"]),
                  patch.object(analysis, "latest", return_value={"key": "new", "revision": revision}),
                  patch.object(analysis, "inventory", return_value=actual),
                  patch.object(analysis.time, "sleep")):
                analysis.verify()
            self.assertIn("verified", (root / "summary").read_text())

    def test_inventory(self):
        files = [("java", "A.java", "FIL"), ("py", "tools/test_a.py", "UTS")]
        self.check_inventory(files)
        for incomplete in (files[1:], files + files, [files[0], ("py", "tools/test_a.py", "FIL")]):
            with self.assertRaisesRegex(SystemExit, "Inventory mismatch"):
                self.check_inventory(incomplete)
        with self.assertRaisesRegex(SystemExit, "No new"):
            self.check_inventory(files, "stale")
