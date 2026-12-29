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
    def test_empty_history(self):
        with patch.object(analysis, "api", return_value={"analyses": []}):
            self.assertEqual(analysis.latest(), {"key": ""})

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

    def test_configuration(self):
        from contextlib import chdir

        modules = list(analysis.modules())
        env = {"JAVA_HOME_21_X64": "/jdk21", "JAVA_HOME_25_X64": "/jdk25"}
        files = ["tools/masa_gates.py", "tools/test_analysis.py", "README.md"]
        with (tempfile.TemporaryDirectory() as tmp, chdir(tmp), patch.dict(os.environ, env),
              patch.object(analysis, "tracked_files", return_value=files),
              patch.object(analysis, "api", return_value={"analyses": [{"key": "previous"}]})):
            for folder, version, _ in modules:
                (folder / "java").mkdir(parents=True)
                output = analysis.OUTPUT / version
                (output / "main").mkdir(parents=True, exist_ok=True)
                (output / "libraries").write_text(f"/deps/{version}.jar")
            with self.assertRaisesRegex(SystemExit, "Missing bytecode"):
                analysis.configure()
            for _, version, _ in modules:
                (analysis.OUTPUT / version / "main" / "Example.class").touch()
            analysis.configure()
            lines = Path("sonar-project.properties").read_text().splitlines()
            settings = dict(line.split("=", 1) for line in lines)
            self.assertEqual(len(lines), len(settings))
            self.assertEqual(settings["sonar.tests"], files[1])
            self.assertIn(files[0], settings["sonar.sources"].split(","))
            self.assertEqual((analysis.OUTPUT / "previous").read_text(), "previous")
            for folder, version, java in modules:
                prefix = folder.name.replace(".", "_") + ".sonar."
                self.assertEqual(settings[prefix + "projectBaseDir"], folder.as_posix())
                self.assertEqual(settings[prefix + "sources"], "java")
                self.assertEqual(settings[prefix + "java.jdkHome"], "/jdk" + java)
                self.assertEqual(settings[prefix + "java.libraries"], f"/deps/{version}.jar")
                self.assertEqual(Path(settings[prefix + "java.binaries"]),
                                 (analysis.OUTPUT / version / "main").resolve())

    def test_multiple_pages(self):
        java = {"language": "java", "path": "A.java", "qualifier": "FIL"}
        test = {"language": "py", "path": "tools/test_a.py", "qualifier": "UTS"}
        pages = [{"paging": {"total": 501}, "components": [java] + [{}] * 499},
                 {"paging": {"total": 501}, "components": [test]}]
        with patch.object(analysis, "api", side_effect=pages) as api:
            self.assertEqual(analysis.inventory(), [
                ("java", "A.java", "FIL"), ("py", "tools/test_a.py", "UTS")])
            self.assertEqual([call.kwargs["p"] for call in api.call_args_list], [1, 2])

    def test_api_query(self):
        import io
        with patch.object(analysis, "urlopen", return_value=io.BytesIO(b'{"total": 25}')) as request:
            self.assertEqual(analysis.api("components/tree", qualifiers="FIL,UTS"), {"total": 25})
            request.assert_called_once_with(
                "https://sonarcloud.io/api/components/tree?qualifiers=FIL%2CUTS", timeout=30)

    def test_revision_file_list(self):
        with (patch.dict(os.environ, {"GITHUB_SHA": "target"}),
              patch.object(analysis.subprocess, "check_output", return_value="one.py\0two words.java\0") as git):
            self.assertEqual(analysis.tracked_files(), ["one.py", "two words.java"])
            self.assertEqual(git.call_args.args[0][-1], "target")
