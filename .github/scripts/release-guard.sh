#!/usr/bin/env bash
#
# Build only the commit pinned by the source job, with the matching version.
# The 1.21.1 build must match the release tag exactly. Other lines are
# independent histories and are checked against their own manifest entry.
#
# Inputs, all environment so the script takes no arguments and stays testable:
#   GUARD_BRANCH         release line for this job
#   GUARD_EXPECTED_SHA   full commit ID recorded in release-sources.json
#   GUARD_EVENT          github.event_name
#   GUARD_REF            github.ref                    (tag pushes)
#   GUARD_INPUT_VERSION  github.event.inputs.version   (workflow_dispatch)
#   GUARD_TAG_LINE       "true" only on the tag-bearing line
#   GUARD_PROPERTIES     path to gradle.properties (default: gradle.properties)
#
# Exit 0 = safe to build. Exit 1 = refused, with the reason on stdout.

set -uo pipefail

branch="${GUARD_BRANCH:-}"
event="${GUARD_EVENT:-push}"
ref="${GUARD_REF:-}"
input="${GUARD_INPUT_VERSION:-}"
tag_line="${GUARD_TAG_LINE:-false}"
props="${GUARD_PROPERTIES:-gradle.properties}"

say()  { printf '%s\n' "$*"; }
warn() { printf '::warning::%s\n' "$*"; }
fail() { printf '::error::%s\n' "$*"; exit 1; }

[ -n "$branch" ] || fail "release-guard: GUARD_BRANCH is not set; refusing to vouch for an unnamed checkout."

# ── Which tag are we releasing? ──────────────────────────────────────────────
if [ "$event" = "workflow_dispatch" ]; then
  raw="$input"
else
  raw="${ref#refs/tags/}"
  [ "$raw" != "$ref" ] || raw=""
fi
# Mirror the suffix strip the release job does, so both read the same version.
tag="${raw%-1.21.1}"

if [ -z "$tag" ]; then
  if [ "$event" = "workflow_dispatch" ]; then
    fail "release-guard: workflow_dispatch supplied no version input; cannot tell what '$branch' is meant to be releasing."
  fi
  fail "release-guard: '$ref' is not a tag ref, but this workflow only publishes from tags."
fi

version="${tag#v}"
say "release-guard: branch '$branch', event '$event', releasing '$tag' (version $version)."

# ── A. Version agreement ─────────────────────────────────────────────────────
[ -f "$props" ] || fail "release-guard: '$props' not found in the '$branch' checkout."

mod_version="$(sed -n 's/^[[:space:]]*mod_version[[:space:]]*=[[:space:]]*\([^[:space:]]*\).*/\1/p' "$props" | head -1)"

if [ -z "$mod_version" ]; then
  fail "release-guard: no mod_version in '$props' at the pinned revision of '$branch'."
fi

if [ "$mod_version" != "$version" ]; then
  say ""
  say "  The pinned '$branch' revision has a different mod version."
  say "    tag being built : $tag  (version $version)"
  say "    $props on $branch : mod_version=$mod_version"
  say ""
  say "  Check that the pinned revision declares the release version."
  fail "release-guard: $branch is at $mod_version but the tag says $version."
fi
say "release-guard: [A] version agreement OK — $branch carries mod_version=$mod_version."

# A same-version descendant is still different code.
expected="${GUARD_EXPECTED_SHA:-}"
head_commit="$(git rev-parse -q --verify 'HEAD^{commit}' 2>/dev/null)"
[[ "$expected" =~ ^[0-9a-f]{40}$ ]] || fail "release-guard: missing or invalid GUARD_EXPECTED_SHA"
[ "$head_commit" = "$expected" ] || fail "release-guard: $branch does not match its pinned commit $expected."

if [ "$tag_line" != "true" ]; then
  say "release-guard: [B] skipped — '$branch' matches its manifest commit."
  exit 0
fi

# The primary checkout fetches full history and tags.
tag_commit="$(git rev-parse -q --verify "refs/tags/${tag}^{commit}" 2>/dev/null)"
if [ -z "$tag_commit" ]; then
  if [ "$event" = "workflow_dispatch" ]; then
    warn "release-guard: tag '$tag' does not exist yet; skipping [B] for '$branch' because this is a manual dispatch."
    exit 0
  fi
  fail "release-guard: tag '$tag' was pushed but does not resolve in the '$branch' checkout."
fi

[ "$tag_commit" = "$head_commit" ] || fail "release-guard: $tag is not the exact $branch commit."
say "release-guard: [B] exact tag match for $branch ($head_commit)."
