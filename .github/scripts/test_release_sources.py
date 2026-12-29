"""Exercise release source selection with real local commits, without publishing."""

import copy
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from release_sources import LINES, PRIMARY, commit, git, main, release_tag, resolve


class ReleaseSourcesTest(unittest.TestCase):
    def setUp(self):
        sandbox = tempfile.TemporaryDirectory()
        self.addCleanup(sandbox.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(sandbox.name)
        git("init", "--quiet", "--initial-branch=fixture")
        git("config", "user.name", "Release Fixture")
        git("config", "user.email", "test@example.invalid")
        git("config", "commit.gpgSign", "false")
        Path("gradle.properties").write_text("mod_version=3.0.4\n", encoding="utf-8")
        git("add", "gradle.properties")
        git("commit", "-qm", "base")
        base = commit("HEAD")
        for line in LINES:
            git("checkout", "-q", "-b", line, base)
            git("commit", "--allow-empty", "-qm", line)
            git("update-ref", "refs/remotes/origin/" + line, commit("HEAD"))
        self.primary = commit(PRIMARY)
        git("tag", "v3.0.4", PRIMARY)
        self.env = {"GITHUB_EVENT_NAME": "push", "GITHUB_REF": "refs/tags/v3.0.4",
                    "GITHUB_SHA": self.primary, "RUNNER_TEMP": sandbox.name,
                    "GITHUB_RUN_ATTEMPT": "1", "GITHUB_OUTPUT": str(Path("outputs").resolve())}

    def advance(self, line):
        git("checkout", "-q", line)
        git("commit", "--allow-empty", "-qm", "same version, different code")
        git("update-ref", "refs/remotes/origin/" + line, commit("HEAD"))

    def test_same_version_descendants_do_not_change_a_rebuild(self):
        self.advance(PRIMARY)
        main(self.env)
        path = Path("release-sources.json")
        saved = json.loads(path.read_text())
        self.assertEqual(saved["commits"][PRIMARY], self.primary)
        self.assertNotEqual(commit(PRIMARY), self.primary)
        for line in LINES:
            self.advance(line)
        self.env["GITHUB_RUN_ATTEMPT"] = "2"
        main(self.env)
        self.assertEqual(json.loads(path.read_text()), saved)
        self.assertNotEqual(commit("26.3"), saved["commits"]["26.3"])
        path.unlink()
        with self.assertRaises(FileNotFoundError):
            main(self.env)

    def test_manual_republish_uses_release_asset_and_fails_if_tag_moved(self):
        saved = resolve("v3.0.4", self.primary)
        self.advance("master")
        real = subprocess.run

        def local_download(cmd, *args, **kwargs):
            if cmd[0] != "gh":
                return real(cmd, *args, **kwargs)
            self.assertEqual(cmd[1:6], ["release", "download", "v3.0.4", "--pattern", "release-sources.json"])
            Path("release-sources.json").write_text(json.dumps(saved))
            return subprocess.CompletedProcess(cmd, 0)

        self.env.update(GITHUB_EVENT_NAME="workflow_dispatch", INPUT_VERSION="v3.0.4-1.21.1")
        with patch("subprocess.run", local_download):
            main(self.env)
            self.assertEqual(json.loads(Path("release-sources.json").read_text()), saved)
            self.advance(PRIMARY)
            git("tag", "-f", "v3.0.4", PRIMARY)
            with self.assertRaises(ValueError):
                main(self.env)

    def test_first_manual_release_freezes_primary_even_before_tag_creation(self):
        git("tag", "-d", "v3.0.4")
        self.advance(PRIMARY)
        pinned = commit(PRIMARY)
        self.env.update(GITHUB_EVENT_NAME="workflow_dispatch", INPUT_VERSION="v3.0.4")
        main(self.env)
        path = Path("release-sources.json")
        first = json.loads(path.read_text())
        self.assertEqual(first["commits"][PRIMARY], pinned)
        self.assertIn("primary=" + pinned, Path("outputs").read_text().splitlines())
        self.advance(PRIMARY)
        self.env["GITHUB_RUN_ATTEMPT"] = "2"
        main(self.env)
        self.assertEqual(json.loads(path.read_text()), first)
        git("tag", "v3.0.4", PRIMARY)
        with self.assertRaises(ValueError):
            main(self.env)

    def test_no_fallback_to_branch_tips_when_release_asset_is_unavailable(self):
        self.env.update(GITHUB_EVENT_NAME="workflow_dispatch", INPUT_VERSION="v3.0.4")
        real = subprocess.run

        def unavailable(cmd, *args, **kwargs):
            if cmd[0] == "gh":
                raise subprocess.CalledProcessError(1, cmd)
            return real(cmd, *args, **kwargs)

        with patch("subprocess.run", unavailable), self.assertRaises(subprocess.CalledProcessError):
            main(self.env)
        self.assertFalse(Path("outputs").exists())
        self.assertFalse(Path("release-sources.json").exists())
        self.env["GITHUB_RUN_ATTEMPT"] = "2"
        for damaged in ("null", "{}", "[]", "{"):
            with self.subTest(damaged=damaged), self.assertRaises(ValueError):
                Path("release-sources.json").write_text(damaged)
                main(self.env)
        self.assertFalse(Path("outputs").exists())

    def test_wrong_line_incomplete_unknown_and_moved_manifest_are_refused(self):
        original = resolve("v3.0.4", self.primary)
        for key, value in [(PRIMARY, commit("master")), ("26.2", self.primary), ("26.3", "main")]:
            bad = copy.deepcopy(original)
            bad["commits"][key] = value
            with self.assertRaises(ValueError):
                resolve("v3.0.4", self.primary, bad)
        del original["commits"]["master"]
        with self.assertRaises(ValueError):
            resolve("v3.0.4", self.primary, original)
        with self.assertRaises(ValueError):
            resolve("v3.0.5", self.primary)
        with self.assertRaises(ValueError):
            release_tag("workflow_dispatch", "", "v3.0.4\nmaster=bad")


if __name__ == "__main__":
    unittest.main()
