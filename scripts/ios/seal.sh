#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Only an encrypted ad hoc build may leave the ephemeral signing runner.
set -euo pipefail
umask 077
[[ "$DESTINATION" == device && "$GITHUB_EVENT_NAME" == workflow_dispatch ]]
: "${IPA_RECIPIENT_CERT_B64:?Missing public recipient certificate}"
ipa="$RUNNER_TEMP/MANTIS.ipa"
test -s "$ipa"
openssl=/opt/homebrew/opt/openssl@3/bin/openssl
if [[ ! -x "$openssl" ]]; then openssl=$(command -v openssl); fi
"$openssl" version | grep -q '^OpenSSL 3\.'
recipient=$(mktemp "$RUNNER_TEMP/recipient.XXXXXXXX")
trap 'unlink "$recipient"' EXIT
printf '%s' "$IPA_RECIPIENT_CERT_B64" | "$openssl" base64 -d -A >"$recipient"
unset IPA_RECIPIENT_CERT_B64
"$openssl" x509 -in "$recipient" -checkend 259200 -noout >/dev/null 2>&1
"$openssl" cms -encrypt -binary -aes-256-gcm -outform DER -in "$ipa" \
  -out "$ipa.cms" "$recipient" 2>/dev/null
test -s "$ipa.cms"
unlink "$ipa"
