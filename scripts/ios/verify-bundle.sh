#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
app=${1:?Expected a MANTIS.app}
platform=${2:?Expected IOS or IOSSIMULATOR}
info="$app/Info.plist"
plist() { /usr/libexec/PlistBuddy -c "Print :$1" "$info"; }
test "$(plist CFBundleIdentifier)" = com.echo6.mantis
test "$(plist CFBundleDisplayName)" = MANTIS
test "$(plist CFBundleExecutable)" = MANTIS
test -f "$app/Assets.car"
test -x "$app/MANTIS"
test ! -e "$app/GoogleService-Info.plist"
xcrun lipo "$app/MANTIS" -verify_arch arm64
xcrun vtool -show-build "$app/MANTIS" | grep -E "platform[[:space:]]+$platform[[:space:]]*$"
python3 - "$app" <<'PY'
import base64, json, pathlib, plistlib, sys
app = pathlib.Path(sys.argv[1])
info = plistlib.loads((app/"Info.plist").read_bytes())
privacy = plistlib.loads((app/"PrivacyInfo.xcprivacy").read_bytes())
reasons = {row["NSPrivacyAccessedAPIType"]: row["NSPrivacyAccessedAPITypeReasons"]
           for row in privacy["NSPrivacyAccessedAPITypes"]}
assert "C617.1" in reasons["NSPrivacyAccessedAPICategoryFileTimestamp"]
assert "35F9.1" in reasons["NSPrivacyAccessedAPICategorySystemBootTime"]
assert "CA92.1" in reasons["NSPrivacyAccessedAPICategoryUserDefaults"]
assert "bluetooth-central" in info["UIBackgroundModes"]
assert "_meshtastic._tcp" in info["NSBonjourServices"]
assert all(info[k] for k in ("NSCameraUsageDescription", "NSLocationWhenInUseUsageDescription",
                              "NSLocalNetworkUsageDescription", "NSBluetoothAlwaysUsageDescription"))
# Check the compiled default resource used by Settings → About, including in the exported IPA.
expansion = base64.b64encode(b"Meshtastic Android Now Tolerates iOS, Somehow")
expected = b"string|mantis_acronym|" + expansion
assert any(expected in resource.read_bytes().splitlines()
           for resource in app.rglob("values/strings.common.cvr")), "Missing MANTIS About text"
for mark in ("ic_mantis.xml", "img_mantis.xml"):
    assert any(app.rglob(mark)), f"Missing MANTIS artwork: {mark}"
assert not any(app.rglob("*.kt")), "Kotlin sources were copied into the app"
credits = json.loads((app/"aboutlibraries.json").read_text())
assert credits["libraries"]
for library in credits["libraries"]:
    assert library.get("licenses"), library["uniqueId"]
    for key in library["licenses"]:
        assert credits["licenses"][key]["content"].strip(), key
PY
echo "Verified MANTIS $(plist CFBundleShortVersionString) ($(plist CFBundleVersion)) for $platform arm64"
