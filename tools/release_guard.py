"""Protect Keycaps assets and advance only an explicitly verified development tag."""
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import unquote
from urllib.request import Request, urlopen
from zipfile import ZipFile

REPO = "Hiveko75/keycaps"
PACK = "WbX4zjj3"
API = "https://api.modrinth.com/v2/"
PROTECTED = {"1.0.0", "1.0.2"}
TARGETS = ("1.21.1", "1.21.11", "26.1.2", "26.2", "26.3", "26.4")


def run(*args):
    return subprocess.check_output(args, text=True).strip()


def request(url, data=None):
    body = None if data is None else json.dumps(data).encode()
    headers = {"User-Agent": "Hiveko75/keycaps release verification", "Content-Type": "application/json"}
    with urlopen(Request(url, data=body, headers=headers), timeout=60) as response:
        return response.read()


def check_pack(file, version):
    if not file["url"].startswith(f"https://cdn.modrinth.com/data/{PACK}/"):
        raise ValueError("Unexpected pack host")
    archive = request(file["url"])
    if hashlib.sha512(archive).hexdigest() != file["hashes"]["sha512"]:
        raise ValueError("Pack checksum mismatch")
    with ZipFile(io.BytesIO(archive)) as pack:
        index = json.loads(pack.read("modrinth.index.json"))
    if not index["files"]:
        raise ValueError("Missing pack contents")
    prefix = f"github.com/{REPO}/releases/download/{version}/".lower()
    for entry in index["files"]:
        if any(prefix in unquote(url).lower() for url in entry["downloads"]):
            raise ValueError(f"Published pack references Keycaps {version}")


def check_publication(release, version):
    hashes = []
    for asset in release["assets"]:
        content = subprocess.check_output([
            "gh", "api", f"repos/{REPO}/releases/assets/{int(asset['id'])}",
            "-H", "Accept: application/octet-stream",
        ])
        if not content or len(content) != asset["size"]:
            raise ValueError("Incomplete release download")
        hashes.append(hashlib.sha512(content).hexdigest())
    matches = json.loads(request(API + "version_files", {"hashes": hashes, "algorithm": "sha512"}))
    if matches != {}:
        raise ValueError("Release asset already on Modrinth")
    versions = json.loads(request(API + f"project/{PACK}/version"))
    if not versions:
        raise ValueError("No published pack history")
    for item in versions:
        packs = [file for file in item["files"] if file["filename"].endswith(".mrpack")]
        if not packs:
            raise ValueError("Cannot verify published pack")
        for file in packs:
            check_pack(file, version)


def tag_sha(version):
    ref = "refs/tags/" + version
    output = run("git", "ls-remote", "origin", ref, ref + "^{}")
    refs = {name: sha for sha, name in (line.split() for line in output.splitlines())}
    if ref + "^{}" in refs:
        raise ValueError("Refusing to move an annotated tag")
    return refs.get(ref, "")


def verify(version, previous, expected):
    if not re.fullmatch(r"\d+\.\d+\.\d+", version) or version in PROTECTED:
        raise ValueError("Protected or invalid release version")
    old = tag_sha(version)
    if previous != old:
        raise ValueError("Expected the verified development commit or an unused version")
    tags = run("gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100", "--jq", ".[].tag_name")
    if (version in tags.splitlines()) != bool(old):
        raise ValueError("Tag and release disagree")
    if old:
        release = json.loads(run("gh", "api", f"repos/{REPO}/releases/tags/{version}"))
        if release.get("immutable") or release["draft"] or release["tag_name"] != version:
            raise ValueError("Cannot replace this release")
        if sorted(asset["name"] for asset in release["assets"]) != expected:
            raise ValueError("Release file set changed")
        check_publication(release, version)
    if tag_sha(version) != old:
        raise ValueError("Tag changed during verification")


def publish(version, previous, revision, expected):
    jars = sorted(Path("dist").glob("*.jar"))
    if [p.name for p in jars] != expected or not all(p.stat().st_size for p in jars):
        raise ValueError("Expected one nonempty jar per target")
    ref = "refs/tags/" + version
    if previous:
        run("git", "merge-base", "--is-ancestor", previous, revision)
        run("git", "push", f"--force-with-lease={ref}:{previous}", "origin", f"{revision}:{ref}")
        if tag_sha(version) != revision:
            raise ValueError("Development tag mismatch")
        run("gh", "release", "upload", version, *map(str, jars), "--clobber")
        run("gh", "release", "edit", version, "--notes-file", "notes.md")
    else:
        run("git", "push", "origin", f"{revision}:{ref}")
        run("gh", "release", "create", version, *map(str, jars), "--verify-tag",
            "--title", f"Keycaps {version}", "--notes-file", "notes.md")
    if tag_sha(version) != revision:
        raise ValueError("Release tag mismatch")


def main():
    props = Path("gradle.properties").read_text()
    version = next(line.split("=", 1)[1] for line in props.splitlines() if line.startswith("mod_version="))
    previous = os.environ.get("DEVELOPMENT_SHA", "")
    revision = os.environ["GITHUB_SHA"]
    if os.environ["GITHUB_REPOSITORY"] != REPO or run("git", "rev-parse", "HEAD") != revision:
        raise ValueError("Unexpected repository or checkout")
    expected = sorted(f"keycaps-{version}+mc{mc}.jar" for mc in TARGETS)
    verify(version, previous, expected)
    if sys.argv[1:] == ["--publish"]:
        publish(version, previous, revision, expected)


if __name__ == "__main__":
    main()
