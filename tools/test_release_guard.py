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
            run.reset_mock()
            guard.publish("1.1.0", "old", "new", ["a.jar"])
            self.assertIn("--force-with-lease=refs/tags/1.1.0:old", run.call_args_list[1].args)
            self.assertIn("--clobber", run.call_args_list[2].args)
            tag.return_value = "wrong"
            for previous in ("", "old"):
                with self.assertRaises(ValueError):
                    guard.publish("1.1.0", previous, "new", ["a.jar"])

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
