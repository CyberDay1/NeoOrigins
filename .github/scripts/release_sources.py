"""Freeze the five source revisions once and validate them on every release attempt."""

import json
import os
from pathlib import Path
import re
import subprocess
import sys

LINES = {"1.21.1": "primary", "master": "master", "26.2": "mc262", "26.3": "mc263", "26.4": "mc264"}
PRIMARY = "1.21.1"


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def commit(ref):
    return git("rev-parse", "--verify", ref + "^{commit}")


def release_tag(event, ref, requested):
    raw = requested.removesuffix("-1.21.1") if event == "workflow_dispatch" else ref.removeprefix("refs/tags/")
    if event not in {"workflow_dispatch", "push"} or (event == "push" and not ref.startswith("refs/tags/")):
        raise ValueError("Expected a version tag push or a manual release")
    if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", raw):
        raise ValueError("Expected a release tag such as v3.0.4")
    return raw


def resolve(tag, tag_commit, saved=None):
    tips = {line: commit("refs/remotes/origin/" + line) for line in LINES}
    if saved is None:
        revisions = {**tips, PRIMARY: tag_commit or tips[PRIMARY]}
    else:
        if not isinstance(saved, dict) or saved.get("tag") != tag:
            raise ValueError("The saved source manifest belongs to a different release")
        revisions = saved.get("commits")
    if not isinstance(revisions, dict) or set(revisions) != set(LINES):
        raise ValueError("Expected one commit for each of the five release lines")
    if tag_commit and revisions[PRIMARY] != tag_commit:
        raise ValueError("The primary source must be the exact tagged commit")
    for line, sha in revisions.items():
        if not isinstance(sha, str) or not re.fullmatch("[0-9a-f]{40}", sha) or commit(sha) != sha:
            raise ValueError(f"Invalid source commit for {line}")
        if subprocess.run(["git", "merge-base", "--is-ancestor", sha, tips[line]]).returncode:
            raise ValueError(f"{sha} is not on the {line} release line")
        props = git("show", f"{sha}:gradle.properties")
        found = re.search(r"(?m)^\s*mod_version\s*=\s*(\S+)", props)
        if not found or found[1] != tag[1:]:
            raise ValueError(f"{line} at {sha} does not declare mod_version={tag[1:]}")
    return {"tag": tag, "commits": revisions}


def main(env=os.environ):
    event = env["GITHUB_EVENT_NAME"]
    tag = release_tag(event, env["GITHUB_REF"], env.get("INPUT_VERSION", ""))
    ref = "refs/tags/" + tag
    tagged = git("tag", "--list", tag) == tag
    primary = commit(ref) if tagged else None
    if event == "push" and (not primary or commit(env["GITHUB_SHA"]) != primary):
        raise ValueError("The pushed tag is missing or has moved")
    path = Path(env["RUNNER_TEMP"]) / "release-sources.json"
    retry = int(env["GITHUB_RUN_ATTEMPT"]) > 1
    if not retry and event == "workflow_dispatch" and tagged:
        # A separate dispatch after publication has a different run ID. Only the
        # manifest attached to this exact release can supply its other four commits.
        subprocess.run(["gh", "release", "download", tag, "--pattern", path.name,
                        "--dir", str(path.parent)], check=True)
        retry = True
    saved = json.loads(path.read_text(encoding="utf-8")) if retry else None
    if retry and not isinstance(saved, dict):
        raise ValueError("Missing or invalid source manifest")
    manifest = resolve(tag, primary, saved)
    path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    with open(env["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("tag=" + tag, file=out)
        for line, key in LINES.items():
            print(key + "=" + manifest["commits"][line], file=out)
    print(path.read_text(encoding="utf-8"))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"Cannot pin source revisions. Reuse the original release run or its manifest. {error}")
