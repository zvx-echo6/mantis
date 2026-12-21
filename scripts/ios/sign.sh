#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
umask 077
[[ "$GITHUB_EVENT_NAME" == workflow_dispatch && "$GITHUB_REPOSITORY" == zvx-echo6/mantis ]]
[[ "$GITHUB_ACTOR" == zvx-echo6 && "$GITHUB_TRIGGERING_ACTOR" == "$GITHUB_ACTOR" && "$GITHUB_RUN_ATTEMPT" == 1 ]]
case "$DESTINATION:$GITHUB_REF" in
  device:refs/heads/main|device:refs/heads/dev|testflight:refs/heads/main|testflight:refs/heads/dev) ;;
  *) exit 1 ;;
esac
[[ "$TEAM_ID" =~ ^[A-Z0-9]{10}$ && "$BUILD_NUMBER" =~ ^[1-9][0-9]{0,3}$ ]]
: "${IOS_DIST_P12_B64:?Missing distribution identity}" "${IOS_DIST_P12_PASSWORD:?Missing identity password}" "${IOS_PROFILE_B64:?Missing profile}"

temp=$(mktemp -d "$RUNNER_TEMP/mantis-sign.XXXXXXXX")
kc="$temp/signing.keychain-db"
installed=
cleanup() {
  security delete-keychain "$kc" >/dev/null 2>&1 || true
  if [[ -n "$installed" && -e "$installed" ]]; then unlink "$installed"; fi
  python3 -c 'import shutil,sys; shutil.rmtree(sys.argv[1])' "$temp"
}
trap cleanup EXIT
trap 'exit 1' INT TERM
# Keep all signing diagnostics private. Only the failing operation's name is reported.
stage="signing preflight"
trap 'echo "::error::MANTIS failed during $stage" >&2' ERR
echo 'Checking the distribution identity and provisioning profile'
printf '%s' "$IOS_DIST_P12_B64" | base64 -D >"$temp/identity.p12"
printf '%s' "$IOS_PROFILE_B64" | base64 -D >"$temp/profile.mobileprovision"
unset IOS_DIST_P12_B64 IOS_PROFILE_B64
security cms -D -i "$temp/profile.mobileprovision" >"$temp/profile.plist" 2>/dev/null
python3 scripts/ios/signing.py profile "$temp"
profile_id=$(/usr/libexec/PlistBuddy -c 'Print UUID' "$temp/profile.plist")
profile_name=$(/usr/libexec/PlistBuddy -c 'Print Name' "$temp/profile.plist")
profiles="$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles"
mkdir -p "$profiles"
test ! -e "$profiles/$profile_id.mobileprovision"
installed="$profiles/$profile_id.mobileprovision"
cp "$temp/profile.mobileprovision" "$installed"

stage="keychain setup"
password=$(uuidgen)
{
  security create-keychain -p "$password" "$kc"
  security set-keychain-settings -lut 10800 "$kc"
  security unlock-keychain -p "$password" "$kc"
  security import "$temp/identity.p12" -P "$IOS_DIST_P12_PASSWORD" -t cert -f pkcs12 \
    -k "$kc" -T /usr/bin/codesign -T /usr/bin/security
  security set-key-partition-list -S apple-tool:,apple:,codesign: -k "$password" "$kc"
  security list-keychains -d user -s "$kc" login.keychain-db
} >/dev/null 2>&1
unset IOS_DIST_P12_PASSWORD password
unlink "$temp/identity.p12"
security find-identity -v -p codesigning "$kc" 2>/dev/null | grep 'Apple Distribution:' >/dev/null
archive="$temp/MANTIS.xcarchive"
stage="release archive"
echo 'Archiving the MANTIS target'
xcodebuild archive -project iosApp/module.xcodeproj -scheme MANTIS -configuration Release \
  -destination 'generic/platform=iOS' -archivePath "$archive" -derivedDataPath "$temp/derived" \
  KOTLIN_CLI_WRAPPER_PATH="$PWD/scripts/ios/release-kotlin.py" \
  CURRENT_PROJECT_VERSION="$BUILD_NUMBER" CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM="$TEAM_ID" \
  CODE_SIGN_IDENTITY="Apple Distribution" PROVISIONING_PROFILE_SPECIFIER="$profile_name" \
  >"$temp/archive.log" 2>&1

verify_signed() {
  local app=$1
  scripts/ios/verify-bundle.sh "$app" IOS
  codesign --verify --deep --strict "$app" >/dev/null 2>&1
  codesign -d --entitlements - "$app" >"$temp/entitlements.plist" 2>/dev/null
  codesign -d --extract-certificates="$temp/code-cert" "$app" >/dev/null 2>&1
  security cms -D -i "$app/embedded.mobileprovision" >"$temp/embedded.plist" 2>/dev/null
  python3 scripts/ios/signing.py bundle "$temp" "$app"
  unlink "$temp/code-cert0"
}
stage="archive verification"
verify_signed "$archive/Products/Applications/MANTIS.app"
stage="IPA export"
xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist "$temp/ExportOptions.plist" \
  -exportPath "$temp/export" >"$temp/export.log" 2>&1
stage="exported IPA verification"
ipas=("$temp"/export/*.ipa)
[[ "${#ipas[@]}" == 1 && -s "${ipas[0]}" ]]
ditto -x -k "${ipas[0]}" "$temp/unpacked"
verify_signed "$temp/unpacked/Payload/MANTIS.app"
mv "${ipas[0]}" "$RUNNER_TEMP/MANTIS.ipa"
echo 'Verified the archive and exported IPA'
