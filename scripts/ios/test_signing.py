# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercise the archive gate using synthetic property lists only."""

import datetime
import plistlib
import tempfile
import unittest
import uuid
from pathlib import Path
from unittest.mock import patch

from signing import APP, inspect_profile, load, main

TEAM = "EXAMPLE123"


class SigningTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        now = datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None, microsecond=0)
        self.entitlements = {
            "application-identifier": TEAM + "." + APP,
            "com.apple.developer.team-identifier": TEAM,
            "get-task-allow": False,
        }
        self.profile = {
            "UUID": str(uuid.uuid4()), "TeamIdentifier": [TEAM], "Name": "Device fixture",
            "Platform": ["iOS"], "CreationDate": now - datetime.timedelta(days=5),
            "ExpirationDate": now + datetime.timedelta(days=7), "ProvisionedDevices": ["sample"],
            "DeveloperCertificates": [b"fixture"], "Entitlements": self.entitlements,
        }

    def write(self, name, content):
        (self.root / (name + ".plist")).write_bytes(plistlib.dumps(content))

    def test_reject_profile_replacements(self):
        for field, value in [
            ("TeamIdentifier", ["OTHERTEAM1"]), ("Platform", ["macOS"]), ("ProvisionsAllDevices", True),
            ("ProvisionedDevices", []), ("ExpirationDate", self.profile["CreationDate"]),
            ("DeveloperCertificates", []), ("Name", ""), ("UUID", "../invalid"),
        ]:
            with self.subTest(field=field), self.assertRaises((SystemExit, ValueError)):
                inspect_profile(dict(self.profile, **{field: value}), TEAM, "device")
        for field, value in [
            ("application-identifier", TEAM + ".*"), ("application-identifier", TEAM + ".other"),
            ("com.apple.developer.team-identifier", "OTHERTEAM1"), ("get-task-allow", True),
        ]:
            with self.subTest(field=field), self.assertRaises(SystemExit):
                inspect_profile(dict(self.profile, Entitlements=dict(self.entitlements, **{field: value})), TEAM, "device")

    @patch.dict("os.environ", TEAM_ID=TEAM, DESTINATION="testflight")
    def test_distribution_methods_are_exclusive(self):
        self.write("profile", self.profile)
        with self.assertRaises(SystemExit):
            main("profile", self.root)
        del self.profile["ProvisionedDevices"]
        with self.assertRaises(SystemExit):
            inspect_profile(self.profile, TEAM, "device")
        self.write("profile", self.profile)
        main("profile", self.root)
        export = load(self.root / "ExportOptions.plist")
        self.assertEqual(export["method"], "app-store-connect")
        self.assertEqual(export["destination"], "export")
        self.assertFalse(export["manageAppVersionAndBuildNumber"])

    @patch.dict("os.environ", TEAM_ID=TEAM, DESTINATION="device", BUILD_NUMBER="41")
    def test_only_verified_device_build_passes(self):
        info = {
            "CFBundleShortVersionString": "0.1.0", "CFBundleVersion": "41", "CFBundleIdentifier": APP,
            "CFBundleDisplayName": "MANTIS", "CFBundleExecutable": "MANTIS", "MantisConfiguration": "Release",
        }
        self.write("profile", self.profile)
        self.write("embedded", self.profile)
        self.write("entitlements", self.entitlements)
        self.write("Info", info)
        certificate = self.root / "code-cert0"
        certificate.write_bytes(b"fixture")
        main("profile", self.root)
        self.assertEqual(load(self.root / "ExportOptions.plist")["method"], "release-testing")
        main("bundle", self.root, self.root)
        for name, original, change in [
            ("embedded", self.profile, {"UUID": str(uuid.uuid4())}),
            ("entitlements", self.entitlements, {"get-task-allow": True}),
            ("Info", info, {"CFBundleVersion": "40"}), ("Info", info, {"MantisConfiguration": "Debug"}),
        ]:
            with self.subTest(name=name), self.assertRaises(SystemExit):
                self.write(name, dict(original, **change))
                main("bundle", self.root, self.root)
            self.write(name, original)
        certificate.write_bytes(b"not-the-signer")
        with self.assertRaises(SystemExit):
            main("bundle", self.root, self.root)


if __name__ == "__main__":
    unittest.main()
