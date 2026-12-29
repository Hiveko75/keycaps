"""Configure one analysis over the original files and check its published inventory."""

import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import urlencode
from urllib.request import urlopen

PROJECT = "Hiveko75_keycaps"
OUTPUT = Path("build/sonar")
LANGUAGES = {"java": "Java", "py": "Python"}


def tracked_files():
    return subprocess.check_output(
        ["git", "ls-tree", "-r", "--name-only", "-z", os.environ["GITHUB_SHA"]],
        text=True,
    ).split("\0")[:-1]


def is_test(path):
    if path.endswith(".java"):
        return "/test/" in path
    name = Path(path).name
    return path.startswith("tools/") and path.endswith(".py") and (
        name.startswith("test_") or name.endswith("_test.py")
    )


def api(endpoint, **params):
    url = f"https://sonarcloud.io/api/{endpoint}?{urlencode(params)}"
    with urlopen(url, timeout=30) as response:
        return json.load(response)


def latest():
    analyses = api("project_analyses/search", project=PROJECT, ps=1)["analyses"]
    return analyses[0] if analyses else {"key": ""}


def modules():
    # Shared sources are written against 26.3. Other targets can rename methods.
    for folder in sorted(Path("platform").glob("mc*/java")):
        target = folder.parent.name[2:]
        version = "26.3" if target == "26" else target
        yield folder.parent, version, "21" if version.startswith("1.21.") else "25"


def configure():
    # tools mixes generators and regression checks. Give each path exactly one scope.
    sources = [".github", "src/main/resources"]
    tests = []
    for path in tracked_files():
        if path.startswith("tools/"):
            (tests if is_test(path) else sources).append(path)
    settings = {
        "sonar.projectKey": PROJECT,
        "sonar.organization": "hiveko75",
        "sonar.sources": ",".join(sources),
        "sonar.tests": ",".join(tests),
        "sonar.python.version": "3.13,3.14",
        "sonar.python.coverage.reportPaths": "build/sonar/python.xml",
        # The root scanner also needs a bytecode directory for Java caching.
        "sonar.java.binaries": str((OUTPUT / "26.3" / "main").resolve()),
        "sonar.sourceEncoding": "UTF-8",
    }
    names = []
    for folder, version, java in modules():
        name = folder.name.replace(".", "_")
        names.append(name)
        out = (OUTPUT / version).resolve()
        libs = (out / "libraries").read_text()
        if not libs or not any((out / "main").rglob("*.class")):
            raise SystemExit(f"Missing bytecode or dependencies for {version}")
        sources = ["java", "resources"]
        prefix = name + ".sonar."
        settings[prefix + "projectBaseDir"] = folder.as_posix()
        settings[prefix + "sources"] = ",".join(s for s in sources if (folder / s).is_dir())
        settings[prefix + "java.source"] = java
        settings[prefix + "java.jdkHome"] = os.environ[f"JAVA_HOME_{java}_X64"]
        settings[prefix + "java.binaries"] = str(out / "main")
        settings[prefix + "java.libraries"] = libs
        reports = [out / "jacoco.xml"]
        if folder.name == "mc26" and (out / "screen.xml").is_file():
            reports.append(out / "screen.xml")

        settings[prefix + "coverage.jacoco.xmlReportPaths"] = ",".join(map(str, reports))
        if (folder / "test").is_dir():
            settings[prefix + "tests"] = "test"
            binaries = [out / "test", out / "main"]
            if (out / "ui").is_dir():
                binaries.append(out / "ui")
            settings[prefix + "java.test.binaries"] = ",".join(map(str, binaries))
            settings[prefix + "java.test.libraries"] = libs
        print(f"{folder} uses Minecraft {version}, Java {java}")
    settings["sonar.modules"] = ",".join(names)
    Path("sonar-project.properties").write_text("".join(f"{k}={v}\n" for k, v in settings.items()))
    (OUTPUT / "previous").write_text(latest()["key"])


def inventory():
    page = 1
    result = []
    while True:
        data = api("components/tree", component=PROJECT, qualifiers="FIL,UTS", ps=500, p=page)
        result.extend((c["language"], c["path"], c["qualifier"]) for c in data["components"]
                      if c.get("language") in LANGUAGES)
        if page * 500 >= data["paging"]["total"]:
            return sorted(result)
        page += 1


def verify():
    revision = os.environ["GITHUB_SHA"]
    previous = (OUTPUT / "previous").read_text()
    expected = sorted((lang, path, "UTS" if is_test(path) else "FIL")
                      for path in tracked_files() for lang in LANGUAGES if path.endswith("." + lang))
    for _ in range(60):
        analysis = latest()
        if analysis["key"] != previous and analysis.get("revision") == revision:
            actual = inventory()
            if latest()["key"] != analysis["key"]:
                raise SystemExit("Analysis changed during verification")
            if actual != expected or not expected:
                print("Missing:", sorted(set(expected) - set(actual)))
                print("Unexpected:", sorted(set(actual) - set(expected)))
                raise SystemExit(f"Inventory mismatch: {len(actual)} reported, {len(expected)} tracked")
            counts = []
            for lang, name in LANGUAGES.items():
                kinds = [kind for language, _, kind in actual if language == lang]
                counts.append(f"{len(kinds)} {name} files ({kinds.count('FIL')} source, {kinds.count('UTS')} test)")
            message = f"SonarQube analysis {analysis['key']} verified {' and '.join(counts)} at {revision}."
            print(message)
            with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
                print(message, file=summary)
            return
        time.sleep(10)
    raise SystemExit(f"No new SonarQube analysis for {revision} within ten minutes")


if __name__ == "__main__":
    {"configure": configure, "verify": verify}[sys.argv[1]]()
