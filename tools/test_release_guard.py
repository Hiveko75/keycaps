"""Test release decisions without invoking Git, GitHub or Modrinth."""
from contextlib import chdir
import hashlib
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import release_guard as guard


def pack(tag):
    data = io.BytesIO()
    with ZipFile(data, "w") as archive:
        url = f"https://github.com/Hiveko75/keycaps/releases/download/{tag}/keycaps.jar"
        archive.writestr("modrinth.index.json", json.dumps({"files": [{"downloads": [url]}]}))
    payload = data.getvalue()
    return payload, {"filename": "pack.mrpack", "url": "https://cdn.modrinth.com/data/WbX4zjj3/file",
                     "hashes": {"sha512": hashlib.sha512(payload).hexdigest()}}


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.release = {"tag_name": "1.1.0", "draft": False,
                        "assets": [{"name": "a.jar", "id": 1, "size": 3}]}

    def test_transport(self):
        with patch.object(guard, "HTTPSConnection") as factory:
            client = factory.return_value
            response = client.getresponse.return_value
            response.status = 200
            response.read.return_value = b"{}"
            self.assertEqual(guard.request(guard.API + "version_files", {}), b"{}")
            self.assertEqual(client.request.call_args.args[:2], ("POST", "/v2/version_files"))
            client.close.assert_called_once()
            response.status = 503
            with self.assertRaises(ValueError):
                guard.request(guard.API)
            with self.assertRaises(ValueError):
                guard.request("http://api.modrinth.com/")
            self.assertEqual(client.close.call_count, 2)

    def test_publication(self):
        for tag, direct, allowed in [("1.0.2", {}, True), ("1.1.0", {}, False),
                                     ("1.0.2", {"file": "listed"}, False)]:
            payload, meta = pack(tag)
            responses = [json.dumps(direct), json.dumps([{"files": [meta]}]), payload]
            with (patch.object(guard, "request", side_effect=responses),
                  patch.object(guard.subprocess, "check_output", return_value=b"jar")):
                if allowed:
                    guard.check_publication(self.release, "1.1.0")
                else:
                    with self.assertRaises(ValueError):
                        guard.check_publication(self.release, "1.1.0")

    def test_incomplete(self):
        with patch.object(guard.subprocess, "check_output", return_value=b"jar"):
            for responses in ([b"{}", b"[]"], [b"{}", b'[{"files":[]}]'], [b"null"]):
                with patch.object(guard, "request", side_effect=responses), self.assertRaises(ValueError):
                    guard.check_publication(self.release, "1.1.0")
            with patch.object(guard, "request", side_effect=TimeoutError), self.assertRaises(TimeoutError):
                guard.check_publication(self.release, "1.1.0")
        with patch.object(guard.subprocess, "check_output", return_value=b"ja"), self.assertRaises(ValueError):
            guard.check_publication(self.release, "1.1.0")
        payload, meta = pack("1.0.0")
        with patch.object(guard, "request", return_value=payload + b"x"), self.assertRaises(ValueError):
            guard.check_pack(meta, "1.1.0")
        meta["url"] = "https://example.org/file"
        with self.assertRaises(ValueError):
            guard.check_pack(meta, "1.1.0")

    def test_version_protection(self):
        for version in ("1.0.0", "1.0.2", "-tag", "1.1.0/other", "1.1.0\n"):
            with self.assertRaises(ValueError):
                guard.verify(version, "", [])
        with patch.object(guard, "run", return_value="abc refs/tags/1.1.0^{}"), self.assertRaises(ValueError):
            guard.tag_sha("1.1.0")
        with patch.object(guard, "run", return_value="abc refs/tags/1.1.0"):
            self.assertEqual(guard.tag_sha("1.1.0"), "abc")
            with self.assertRaises(ValueError):
                guard.verify("1.1.0", "", [])

    def test_development(self):
        with (patch.object(guard, "tag_sha", return_value="old") as tag,
              patch.object(guard, "run") as run, patch.object(guard, "check_publication") as check):
            for change in ({}, {"immutable": True}, {"draft": True}, {"assets": []}):
                run.side_effect = ["1.1.0", json.dumps(self.release | change)]
                if change:
                    with self.assertRaises(ValueError):
                        guard.verify("1.1.0", "old", ["a.jar"])
                else:
                    guard.verify("1.1.0", "old", ["a.jar"])
                    check.assert_called_once()
            run.side_effect = [""]
            with self.assertRaises(ValueError):
                guard.verify("1.1.0", "old", [])
            tag.side_effect = ["", "changed"]
            run.side_effect = [""]
            with self.assertRaises(ValueError):
                guard.verify("1.1.0", "", [])

    def test_publication_commands(self):
        with (tempfile.TemporaryDirectory() as tmp, chdir(tmp), patch.object(guard, "run") as run,
              patch.object(guard, "tag_sha", return_value="new") as tag):
            with self.assertRaises(ValueError):
                guard.publish("1.1.0", "", "new", ["a.jar"])
            Path("dist").mkdir()
            Path("dist/a.jar").write_bytes(b"jar")
            guard.publish("1.1.0", "", "new", ["a.jar"])
            self.assertIn("--verify-tag", run.call_args.args)
            self.assertIn(str(Path("dist/a.jar")), run.call_args.args)
            tag.return_value = "wrong"
            with self.assertRaises(ValueError):
                guard.publish("1.1.0", "", "new", ["a.jar"])

    def test_six_assets(self):
        names = sorted(f"keycaps-1.1.0+mc{mc}.jar" for mc in guard.TARGETS)
        with (tempfile.TemporaryDirectory() as tmp, chdir(tmp), patch.object(guard, "run") as run,
              patch.object(guard, "tag_sha", return_value="new")):
            Path("dist").mkdir()
            for name in names:
                Path("dist", name).write_bytes(b"fixture")
            guard.publish("1.1.0", "", "new", names)
            self.assertEqual(list(run.call_args.args[4:10]), [str(Path("dist", n)) for n in names])

    def test_staged_swap(self):
        for failure in ("upload", "checksum", "rename", "push", None):
            with self.subTest(failure=failure):
                self.simulate(failure)

    def test_resume_finalization(self):
        for failure in ("notes", "cleanup"):
            for same_commit in (False, True):
                with self.subTest(failure=failure, same_commit=same_commit):
                    self.simulate(failure, same_commit)

    @staticmethod
    def change_file(files, failure, args):
        asset_id = int(args[4].split("/")[-1])
        if args[3] == "DELETE":
            if failure == "cleanup" and asset_id == 2:
                raise OSError("cleanup")
            del files[asset_id]
        else:
            files[asset_id] = args[6].split("=", 1)[1]
            if failure == "rename" and asset_id == 4 and files[4] == "b.jar":
                raise OSError("lost response")

    def simulate(self, failure, same_commit=False):
        revision = "b" * 40
        previous = revision if same_commit else "a" * 40
        tag = [previous]
        files = {1: "a.jar", 2: "b.jar"}
        originals = files.copy()
        digest = "sha256:" + hashlib.sha256(b"new").hexdigest()

        def snapshot():
            assets = [{"name": name, "id": i, "digest": digest, "state": "uploaded"}
                      for i, name in files.items()]
            return json.dumps({"tag_name": "1.1.0", "draft": False, "assets": assets})

        def command(*args):
            if args[:3] == ("gh", "api", "--paginate"):
                return "1.1.0"
            if args[:3] == ("gh", "release", "edit") and failure == "notes":
                raise OSError("notes")
            if args[:3] == ("gh", "release", "upload"):
                self.assertNotIn(3, files)
                files[3] = Path(args[4]).name
                if failure == "upload":
                    raise OSError("upload")
                files[4] = Path(args[5]).name
            elif args[:3] == ("gh", "api", "--method"):
                self.change_file(files, failure, args)
            elif args[:2] == ("git", "push"):
                self.assertIn(f"--force-with-lease=refs/tags/1.1.0:{previous}", args)
                self.assertEqual(files[3], "a.jar")
                self.assertEqual(files[4], "b.jar")
                if failure == "push":
                    raise OSError("push")
                tag[0] = revision
            return snapshot()

        with (tempfile.TemporaryDirectory() as tmp, chdir(tmp),
              patch.dict(os.environ, {"GITHUB_SHA": revision, "GITHUB_RUN_ID": "42", "GITHUB_RUN_ATTEMPT": "1"}),
              patch.object(guard, "run", side_effect=command),
              patch.object(guard, "tag_sha", side_effect=lambda version: tag[0])):
            Path("dist").mkdir()
            for name in files.values():
                Path("dist", name).write_bytes(b"bad" if failure == "checksum" else b"new")
            names = ["a.jar", "b.jar"]
            args = ("1.1.0", previous, revision, names, json.loads(snapshot()))
            if failure in ("notes", "cleanup"):
                with self.assertRaises(OSError):
                    guard.publish(*args)
                self.assertEqual(tag[0], revision)
                self.assertEqual(1 in files, failure == "notes")
                failure = None
                with patch.object(guard, "check_publication") as check:
                    release = guard.verify("1.1.0", previous, names)
                    check.assert_called_once()
                modified = json.loads(snapshot())
                modified["assets"][-1]["digest"] = "changed"
                with self.assertRaises(ValueError):
                    guard.backups(modified, names, revision, previous)
                with self.assertRaises(ValueError):
                    guard.backups(release, names, revision, "c" * 40)
                guard.publish(*args[:-1], release)
                self.assertEqual(files, {3: "a.jar", 4: "b.jar"})
            elif failure:
                with self.assertRaises((ValueError, OSError)):
                    guard.publish(*args)
                self.assertEqual(files, originals)
                self.assertEqual(tag[0], previous)
            else:
                guard.publish(*args)
                self.assertEqual(files, {3: "a.jar", 4: "b.jar"})
                self.assertEqual(tag[0], revision)

    def test_entry_point(self):
        env = {"GITHUB_SHA": "new", "GITHUB_REPOSITORY": guard.REPO, "DEVELOPMENT_SHA": ""}
        with (patch.dict(os.environ, env), patch.object(guard, "run", return_value="new") as run,
              patch.object(guard, "verify") as verify, patch.object(guard, "publish") as publish,
              patch.object(guard.sys, "argv", ["guard"]) as args):
            guard.main()
            verify.assert_called_once()
            publish.assert_not_called()
            args.append("--publish")
            guard.main()
            publish.assert_called_once()
            run.return_value = "other"
            with self.assertRaises(ValueError):
                guard.main()
