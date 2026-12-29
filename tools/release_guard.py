"""Protect Keycaps assets and advance only an explicitly verified development tag."""
import hashlib
import io
import json
import os
from http.client import HTTPSConnection
from pathlib import Path
import re
import shutil
import tempfile
import subprocess
import sys
from urllib.parse import unquote, urlsplit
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
    target = urlsplit(url)
    if target.scheme != "https" or target.netloc not in {"api.modrinth.com", "cdn.modrinth.com"}:
        raise ValueError("Untrusted publication endpoint")
    connection = HTTPSConnection(target.netloc, timeout=60)
    try:
        connection.request("GET" if body is None else "POST", target.path, body, headers)
        response = connection.getresponse()
        if response.status != 200:
            raise ValueError(f"Modrinth returned {response.status}")
        return response.read()
    finally:
        connection.close()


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
            "/usr/bin/gh", "api", f"repos/{REPO}/releases/assets/{int(asset['id'])}",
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


def manifest(items):
    values = sorted((item["name"], item["digest"]) for item in items)
    return hashlib.sha256(json.dumps(values).encode()).hexdigest()


def backups(release, expected, old, previous):
    """Recognize only a complete swap at the current revision, including after partial cleanup."""
    items = release["assets"]
    names = [item["name"] for item in items]
    if sorted(names) == expected:
        return []
    live = [item for item in items if item["name"] in expected]
    pending = [item for item in items if item["name"] not in expected]
    if sorted(item["name"] for item in live) != expected or not previous or old != os.environ.get("GITHUB_SHA"):
        raise ValueError("Release file set changed")
    if any(item["state"] != "uploaded" for item in live):
        raise ValueError("Incomplete replacement")
    prefix = f"backup-{old}-{manifest(live)}-"
    validate_batch(pending, prefix, expected, previous, old)
    return pending


def validate_batch(pending, prefix, expected, previous, old):
    batch = set()
    for item in pending:
        name = item["name"]
        match = re.fullmatch(r"([0-9a-f]{40})-([0-9]+)-([0-9]+)-(.+)", name.removeprefix(prefix))
        if not name.startswith(prefix) or not match or match[4] not in expected:
            raise ValueError("Unexpected release backup")
        if previous not in (old, match[1]):
            raise ValueError("Backup belongs to another replacement")
        batch.add(match.groups()[:3])
    if len(batch) != 1:
        raise ValueError("Mixed backup sets")


def verify(version, previous, expected):
    if not re.fullmatch(r"\d+\.\d+\.\d+", version) or version in PROTECTED:
        raise ValueError("Protected or invalid release version")
    old = tag_sha(version)
    if previous != old and (not previous or not old or old != os.environ.get("GITHUB_SHA")):
        raise ValueError("Expected the verified development commit or an unused version")
    tags = run("gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100", "--jq", ".[].tag_name")
    if (version in tags.splitlines()) != bool(old):
        raise ValueError("Tag and release disagree")
    release = None
    if old:
        release = json.loads(run("gh", "api", f"repos/{REPO}/releases/tags/{version}"))
        if release.get("immutable") or release["draft"] or release["tag_name"] != version:
            raise ValueError("Cannot replace this release")
        pending = backups(release, expected, old, previous)
        if previous != old and not pending:
            raise ValueError("Unexpected commit for development release")
        check_publication(release, version)
    if tag_sha(version) != old:
        raise ValueError("Tag changed during verification")
    return release


def assets(version):
    release = json.loads(run("gh", "api", f"repos/{REPO}/releases/tags/{version}"))
    return {item["name"]: item for item in release["assets"]}


def change_asset(item, name=None):
    endpoint = f"repos/{REPO}/releases/assets/{int(item['id'])}"
    if name is None:
        run("gh", "api", "--method", "DELETE", endpoint)
    else:
        run("gh", "api", "--method", "PATCH", endpoint, "-f", "name=" + name)


def stage(version, jars, prefix):
    with tempfile.TemporaryDirectory() as tmp:
        uploads = [shutil.copyfile(jar, Path(tmp) / (prefix + jar.name)) for jar in jars]
        run("gh", "release", "upload", version, *map(str, uploads))
    current = assets(version)
    for jar in jars:
        incoming = current[prefix + jar.name]
        digest = "sha256:" + hashlib.sha256(jar.read_bytes()).hexdigest()
        if incoming["state"] != "uploaded" or incoming["digest"] != digest:
            raise ValueError("Staged asset failed verification")
    return current


def restore(version, original, prefix, backup_prefix):
    # Recover by remote IDs even if a PATCH succeeded but its response was lost.
    current = assets(version)
    for name, old in original.items():
        backup = current.get(backup_prefix + name)
        if backup and backup["id"] == old["id"]:
            if name in current:
                change_asset(current[name], prefix + name)
            change_asset(backup, name)
    for name, item in assets(version).items():
        if name.startswith(prefix):
            change_asset(item)


def finalize(version, revision, old_files):
    if tag_sha(version) != revision:
        raise ValueError("Development tag mismatch. Backups retained.")
    run("gh", "release", "edit", version, "--notes-file", "notes.md")
    for old in old_files:
        change_asset(old)


def replace(version, previous, revision, jars, release):
    run("git", "merge-base", "--is-ancestor", previous, revision)
    original = {item["name"]: item for item in release["assets"]}
    live = [{"name": jar.name, "digest": "sha256:" + hashlib.sha256(jar.read_bytes()).hexdigest()} for jar in jars]
    batch = f"{os.environ['GITHUB_RUN_ID']}-{os.environ['GITHUB_RUN_ATTEMPT']}"
    backup_prefix = f"backup-{revision}-{manifest(live)}-{previous}-{batch}-"
    prefix = f"staged-{batch}-"
    ref = "refs/tags/" + version
    try:
        current = stage(version, jars, prefix)
        if tag_sha(version) != previous or any(current[n]["id"] != old["id"] for n, old in original.items()):
            raise ValueError("Development release changed during staging")
        for name, old in original.items():
            change_asset(old, backup_prefix + name)
            change_asset(current[prefix + name], name)
        final = assets(version)
        if any(final[n]["id"] != current[prefix + n]["id"] for n in original):
            raise ValueError("Asset swap incomplete")
        if previous != revision:
            run("git", "push", f"--force-with-lease={ref}:{previous}", "origin", f"{revision}:{ref}")
    except (OSError, KeyError, ValueError, subprocess.CalledProcessError):
        if tag_sha(version) == previous:
            restore(version, original, prefix, backup_prefix)
        raise
    finalize(version, revision, original.values())


def publish(version, previous, revision, expected, release=None):
    jars = sorted(Path("dist").glob("*.jar"))
    if [p.name for p in jars] != expected or not all(p.stat().st_size for p in jars):
        raise ValueError("Expected one nonempty jar per target")
    ref = "refs/tags/" + version
    if previous:
        pending = backups(release, expected, revision, previous)
        if pending:
            # Retry notes and cleanup only. Never swap a second time on recovery.
            finalize(version, revision, pending)
        else:
            replace(version, previous, revision, jars, release)
    else:
        run("git", "push", "origin", f"{revision}:{ref}")
        run("gh", "release", "create", version, *map(str, jars), "--verify-tag",
            "--title", f"Keycaps {version}", "--notes-file", "notes.md")
    if tag_sha(version) != revision:
        raise ValueError("Release tag mismatch")


def main():
    props = Path("gradle.properties").read_text()
    versions = [line.split("=", 1)[1] for line in props.splitlines() if line.startswith("mod_version=")]
    if len(versions) != 1:
        raise ValueError("Expected one mod_version")
    version = versions[0]
    previous = os.environ.get("DEVELOPMENT_SHA", "")
    revision = os.environ["GITHUB_SHA"]
    if os.environ["GITHUB_REPOSITORY"] != REPO or run("git", "rev-parse", "HEAD") != revision:
        raise ValueError("Unexpected repository or checkout")
    expected = sorted(f"keycaps-{version}+mc{mc}.jar" for mc in TARGETS)
    release = verify(version, previous, expected)
    if sys.argv[1:] == ["--publish"]:
        publish(version, previous, revision, expected, release)


if __name__ == "__main__":
    main()
