# SPDX-License-Identifier: GPL-3.0-or-later
"""Copy only the screenshots named by NavigationTests from an xcresult export."""

import json
import pathlib
import shutil
import sys


def collect(source, destination):
    manifest = json.loads((source / "manifest.json").read_text())
    required = {
        "MANTIS-Welcome", "MANTIS-Connect", "MANTIS-Demo", "MANTIS-Nodes",
        "MANTIS-Messages", "MANTIS-Map", "MANTIS-Settings", "MANTIS-About",
        "MANTIS-EmptyDraft", "MANTIS-FormattedDraft", "MANTIS-DirectMessages",
    }
    destination.mkdir(parents=True, exist_ok=True)
    for case in manifest:
        if "testSharedShellWithDemoRadio" not in case.get("testIdentifier", ""):
            continue
        for item in case.get("attachments", []):
            label = item.get("suggestedHumanReadableName", "")
            name = next((n for n in required if label.startswith(n)), None)
            if name is None:
                continue
            path = (source / item["exportedFileName"]).resolve()
            if path.parent != source.resolve() or not path.is_file():
                raise ValueError("Unexpected screenshot path")
            with path.open("rb") as stream:
                signature = stream.read(8)
            if signature == b"\x89PNG\r\n\x1a\n":
                ext = ".png"
            elif signature.startswith(b"\xff\xd8\xff"):
                ext = ".jpg"
            else:
                raise ValueError("Unexpected screenshot type")
            shutil.copyfile(path, destination / (name + ext))
            required.remove(name)
    if required:
        raise ValueError(f"Missing simulator screenshots: {sorted(required)}")


if __name__ == "__main__":
    collect(*map(pathlib.Path, sys.argv[1:]))
