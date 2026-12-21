#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# This job has write access. Never check out a file from upstream, merge locally, or execute incoming scripts here.
set -euo pipefail

repo=zvx-echo6/mantis
source=https://github.com/meshtastic/Meshtastic-Android.git
# Bind writes to this independent repository, even if it is transferred or replaced.
[[ "$GITHUB_REPOSITORY" == "$repo" && "$GITHUB_REPOSITORY_ID" == 1504963003 ]]
[[ "$(gh api "repos/$repo" --jq '[.id,.full_name,.visibility,.fork,.default_branch] | @tsv')" == \
  $'1504963003\tzvx-echo6/mantis\tpublic\tfalse\tdev' ]]
[[ "$(git remote get-url --push origin)" =~ ^https://github\.com/zvx-echo6/mantis(\.git)?$ ]]
export GIT_TERMINAL_PROMPT=0
origin_git() { git -c 'credential.helper=!gh auth git-credential' "$@"; }
report() { printf '%s\n' "$1" | tee -a "$GITHUB_STEP_SUMMARY"; }
halt() { report "$1"; echo "::error::$1"; exit 1; }

origin_git fetch --no-tags origin refs/heads/dev:refs/remotes/origin/dev refs/heads/upstream:refs/remotes/origin/upstream
git fetch --no-tags "$source" refs/heads/main
tip=$(git rev-parse FETCH_HEAD)
old=$(git rev-parse refs/remotes/origin/upstream)
base=$(git rev-parse refs/remotes/origin/dev)
report "Comparing $old with [upstream main](https://github.com/meshtastic/Meshtastic-Android/commit/$tip) against dev $base."

git merge-base --is-ancestor "$old" "$tip" || halt "Upstream history diverged. Manual review is required."
if [[ "$tip" != "$old" ]]; then
  if ! git diff --quiet "$old" "$tip" -- .github/workflows; then
    halt "The upstream workflow set changed. Import it with Actions disabled after reviewing the changes."
  fi
  # Historical signatures remain byte-for-byte intact. New unsigned imports need an owner's exception.
  while read -r revision; do
    if ! git cat-file commit "$revision" | sed '/^$/,$d' | grep '^gpgsig ' >/dev/null; then
      halt "Unsigned upstream commit $revision requires a manual import."
    fi
  done < <(git rev-list "$old..$tip")
  # A normal, single-ref push refuses a non-fast-forward even if the remote changed after our fetch.
  origin_git push origin "$tip:refs/heads/upstream"
  report "Updated upstream to $tip."
fi
if git merge-base --is-ancestor "$tip" "$base"; then
  report "dev already contains this upstream revision."
  exit 0
fi

pr=$(gh pr list --repo "$repo" --state open --head upstream --base dev --json number --jq '.[0].number // empty')
if [[ -z "$pr" ]]; then
  gh pr create --repo "$repo" --base dev --head upstream --title 'Review upstream Android changes' \
    --body "Review the upstream changes before merging. Check the MANTIS app, branding and iOS tests. This branch is never merged automatically."
  pr=$(gh pr list --repo "$repo" --state open --head upstream --base dev --json number --jq '.[0].number // empty')
elif [[ "$old" == "$tip" && "$GITHUB_EVENT_NAME" == schedule ]]; then
  report "No new upstream commits. PR #$pr is open."
  exit 0
fi
[[ "$pr" =~ ^[0-9]+$ ]] || halt "The synchronization PR could not be confirmed."
report "[Review PR #$pr](https://github.com/$repo/pull/$pr)."

if ! tree=$(git merge-tree --write-tree "$base" "$tip"); then
  gh pr comment "$pr" --repo "$repo" --body "The merge of $tip into dev $base has conflicts. Resolve them on a feature branch and keep the upstream branch pristine."
  halt "PR #$pr has merge conflicts. No MANTIS branches were changed."
fi
tree=${tree%%$'\n'*}
if ! git diff --quiet "$base" "$tree" -- .github/workflows; then
  halt "The candidate changes active workflows. Resolve on a reviewed feature branch."
fi

# Validate GitHub's exact two-parent merge in a new, read-only job. GitHub may take time to publish the merge ref.
for attempt in {1..12}; do
  if origin_git fetch --no-tags origin "refs/pull/$pr/merge" 2>/dev/null; then
    sha=$(git rev-parse FETCH_HEAD)
    if [[ "$(git rev-parse "$sha^1")" == "$base" && "$(git rev-parse "$sha^2")" == "$tip" &&
          "$(git rev-parse "$sha^{tree}")" == "$tree" ]]; then
      echo "candidate=$sha" >> "$GITHUB_OUTPUT"
      exit 0
    fi
  fi
  sleep 5
done
halt "GitHub did not provide a merge commit matching both refs and the reviewed tree. Retry the synchronization."
