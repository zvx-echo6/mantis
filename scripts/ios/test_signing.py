# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercise the archive gate with fixtures and a disposable local signature on macOS."""

import datetime
import plistlib
import subprocess
import sys
import tempfile
import unittest
import uuid
from pathlib import Path
from unittest.mock import patch

from signing import APP, inspect_profile, load, main, signed_entitlements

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
    @patch("signing.signed_entitlements")
    def test_only_verified_device_build_passes(self, extract):
        info = {
            "CFBundleShortVersionString": "0.1.0", "CFBundleVersion": "41", "CFBundleIdentifier": APP,
            "CFBundleDisplayName": "MANTIS", "CFBundleExecutable": "MANTIS", "MantisConfiguration": "Release",
        }
        self.write("profile", self.profile)
        self.write("embedded", self.profile)
        extract.return_value = self.entitlements
        self.write("Info", info)
        certificate = self.root / "code-cert0"
        certificate.write_bytes(b"fixture")
        main("profile", self.root)
        self.assertEqual(load(self.root / "ExportOptions.plist")["method"], "release-testing")
        main("bundle", self.root, self.root)
        for name, original, change in [
            ("embedded", self.profile, {"UUID": str(uuid.uuid4())}),
            ("Info", info, {"CFBundleVersion": "40"}), ("Info", info, {"MantisConfiguration": "Debug"}),
        ]:
            with self.subTest(name=name), self.assertRaises(SystemExit):
                self.write(name, dict(original, **change))
                main("bundle", self.root, self.root)
            self.write(name, original)
        extract.return_value = dict(self.entitlements, **{"get-task-allow": True})
        with self.assertRaisesRegex(SystemExit, "debug entitlements"):
            main("bundle", self.root, self.root)
        extract.return_value = self.entitlements
        certificate.unlink()
        with self.assertRaisesRegex(SystemExit, "certificate extraction"):
            main("bundle", self.root, self.root)
        certificate.write_bytes(b"not-the-signer")
        with self.assertRaises(SystemExit):
            main("bundle", self.root, self.root)

    @patch("signing.subprocess.run")
    def test_extract_requires_machine_readable_entitlements(self, run):
        run.return_value = subprocess.CompletedProcess([], 0, stdout=plistlib.dumps(self.entitlements))
        self.assertEqual(signed_entitlements(self.root), self.entitlements)
        run.assert_called_once_with(
            ["codesign", "--display", "--entitlements", "-", "--xml", str(self.root)], capture_output=True
        )
        for output in (b"[Dict]\n", b"", plistlib.dumps([])):
            run.return_value = subprocess.CompletedProcess([], 0, stdout=output)
            with self.assertRaisesRegex(SystemExit, "entitlement format"):
                signed_entitlements(self.root)
        run.return_value = subprocess.CompletedProcess([], 1, stdout=plistlib.dumps(self.entitlements))
        with self.assertRaisesRegex(SystemExit, "entitlement extraction"):
            signed_entitlements(self.root)

    @unittest.skipUnless(sys.platform == "darwin", "requires Apple's codesign")
    def test_real_codesign_entitlements(self):
        # Sign a throwaway Mach-O without a keychain identity or a provisioning profile.
        binary = self.root / "test executable"
        self.write("fixture", self.entitlements)
        subprocess.run(
            ["xcrun", "clang", "-x", "c", "-", "-o", str(binary)], input=b"int main(void) { return 0; }",
            check=True, capture_output=True,
        )
        subprocess.run(
            ["codesign", "--force", "--sign", "-", "--entitlements", str(self.root / "fixture.plist"), str(binary)],
            check=True, capture_output=True,
        )
        check = signed_entitlements(binary)
        self.assertEqual(check, self.entitlements)


if __name__ == "__main__":
    unittest.main()
