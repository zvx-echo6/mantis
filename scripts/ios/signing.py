# SPDX-License-Identifier: GPL-3.0-or-later
"""Validate the requested distribution method and the code actually signed by Xcode."""

import datetime
import os
import plistlib
import re
import subprocess
import sys
import uuid
from pathlib import Path
from xml.parsers.expat import ExpatError

APP = "com.echo6.mantis"


def require(condition, what):
    if not condition:
        raise SystemExit("Distribution verification failed for " + what)


def load(path):
    with path.open("rb") as f:
        return plistlib.load(f)


def signed_entitlements(app):
    # Modern codesign displays a human-readable description unless XML is requested (Apple TN3125).
    result = subprocess.run(
        ["codesign", "--display", "--entitlements", "-", "--xml", str(app)], capture_output=True
    )
    require(result.returncode == 0, "entitlement extraction")
    try:
        entitlements = plistlib.loads(result.stdout)
    except (plistlib.InvalidFileException, ExpatError, ValueError):
        raise SystemExit("Distribution verification failed for entitlement format") from None
    require(isinstance(entitlements, dict), "entitlement format")
    return entitlements


def check_identity(entitlements, team):
    require(entitlements.get("application-identifier") == team + "." + APP, "application identifier")
    require(entitlements.get("com.apple.developer.team-identifier") == team, "team identifier")
    require(entitlements.get("get-task-allow", False) is False, "debug entitlements")


def inspect_profile(profile, team, mode):
    require(mode in ("device", "testflight"), "destination")
    require(re.fullmatch("[0-9A-Z]{10}", team), "team format")
    require(profile["TeamIdentifier"] == [team], "profile team")
    require("iOS" in profile["Platform"], "platform")
    require(str(uuid.UUID(profile["UUID"])).upper() == profile["UUID"].upper(), "profile UUID")
    require(profile["Name"] and profile["Name"].isprintable(), "profile name")
    now = datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None)
    require(profile["CreationDate"] <= now < profile["ExpirationDate"], "validity period")
    require(profile["DeveloperCertificates"], "allowed signing certificates")
    require(not profile.get("ProvisionsAllDevices"), "enterprise profile")
    if mode == "device":
        require(bool(profile.get("ProvisionedDevices")), "registered devices")
    else:
        require("ProvisionedDevices" not in profile, "App Store profile")
    require(profile["Entitlements"].get("get-task-allow") is False, "distribution profile")
    check_identity(profile["Entitlements"], team)


def main(stage, directory, app=None):
    root = Path(directory)
    team = os.environ["TEAM_ID"]
    mode = os.environ["DESTINATION"]
    profile = load(root / "profile.plist")
    inspect_profile(profile, team, mode)
    if stage == "profile":
        export = {
            "method": "release-testing" if mode == "device" else "app-store-connect",
            "destination": "export",
            "teamID": team,
            "signingStyle": "manual",
            "signingCertificate": "Apple Distribution",
            "provisioningProfiles": {APP: profile["UUID"]},
            "manageAppVersionAndBuildNumber": False,
        }
        with (root / "ExportOptions.plist").open("wb") as f:
            plistlib.dump(export, f)
        return
    require(stage == "bundle" and app, "operation")
    info = load(Path(app) / "Info.plist")
    require(info["CFBundleVersion"] == os.environ["BUILD_NUMBER"], "build number")
    require(info["CFBundleDisplayName"] == info["CFBundleExecutable"] == "MANTIS", "app name")
    require(info["CFBundleIdentifier"] == APP, "bundle identifier")
    require(info["MantisConfiguration"] == "Release", "configuration")
    require(re.fullmatch(r"\d+\.\d+\.\d+", info["CFBundleShortVersionString"]), "marketing version")
    embedded = load(root / "embedded.plist")
    inspect_profile(embedded, team, mode)
    require(embedded == profile, "embedded profile")
    certificate = root / "code-cert0"
    require(certificate.is_file(), "certificate extraction")
    require(certificate.read_bytes() in embedded["DeveloperCertificates"], "signing identity")
    check_identity(signed_entitlements(app), team)


if __name__ == "__main__":
    try:
        main(*sys.argv[1:])
    except (ValueError, KeyError, TypeError, OSError, AttributeError, plistlib.InvalidFileException):
        sys.exit("Distribution verification failed. Check the signed application and profile format.")
