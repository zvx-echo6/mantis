#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
umask 077
[[ "$GITHUB_REPOSITORY" == zvx-echo6/mantis && ( "$GITHUB_REF" == refs/heads/main || "$GITHUB_REF" == refs/heads/dev ) ]]
[[ "$GITHUB_EVENT_NAME" == workflow_dispatch && "$GITHUB_RUN_ATTEMPT" == 1 ]]
[[ "$GITHUB_ACTOR" == zvx-echo6 && "$GITHUB_TRIGGERING_ACTOR" == "$GITHUB_ACTOR" ]]
[[ "$DESTINATION" == testflight && "$CONFIRM" == 'UPLOAD MANTIS' ]]
[[ "$ASC_KEY_ID" =~ ^[A-Z0-9]{10}$ && "$ASC_ISSUER_ID" =~ ^[A-Fa-f0-9-]{36}$ ]]
test -s "$RUNNER_TEMP/MANTIS.ipa"
dir=$(mktemp -d "$RUNNER_TEMP/mantis-upload.XXXXXXXX")
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$dir"' EXIT
trap 'exit 1' INT TERM
cd "$dir"
mkdir private_keys
printf '%s' "$ASC_KEY_P8_B64" | base64 -D >"private_keys/AuthKey_$ASC_KEY_ID.p8"
unset ASC_KEY_P8_B64
if ! xcrun altool --upload-app -f "$RUNNER_TEMP/MANTIS.ipa" -t ios \
  --apiKey "$ASC_KEY_ID" --apiIssuer "$ASC_ISSUER_ID" >upload.log 2>&1; then
  echo "::error::Apple upload failed. Check the build status in App Store Connect before any new dispatch."
  exit 1
fi
echo "Apple accepted the upload for processing. No tester groups were assigned by this workflow."
