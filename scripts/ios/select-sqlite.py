# SPDX-License-Identifier: GPL-3.0-or-later
"""Link Room and MapLibre to one FTS5-capable SQLite without editing any dependency or Kotlin task output."""

import os
import shutil
import subprocess
from pathlib import Path


def archive(*arguments):
    return subprocess.check_output(["xcrun", "ar", *arguments])


def members(library):
    return archive("-t", library).decode().splitlines()


def select(products, derived):
    # The preceding Kotlin CLI phase re-creates this symlink for every Xcode build.
    link = products / "KotlinModules.framework"
    if not link.is_symlink():
        raise SystemExit("Kotlin integration did not publish the expected framework link")
    source = link.resolve(strict=True)
    staged = derived / "MantisLink" / link.name
    if source == staged.resolve():
        return
    library = source / "KotlinModules"
    objects = members(library)
    room, maps = "sqlite3.o", "sqlite3.c.o"
    if maps not in objects or room not in objects:
        return
    # MapLibre embeds SQLite 3.45.3 without FTS5. AndroidX embeds SQLite 3.53.4 with FTS5,
    # required by packet_fts. Both static objects define the same public SQLite entry points.
    if objects.count(room) != 1 or objects.count(maps) != 1:
        raise SystemExit("Unexpected SQLite object layout in the Kotlin framework")
    if b"ENABLE_FTS5" not in archive("-p", library, room) or b"ENABLE_FTS5" in archive("-p", library, maps):
        raise SystemExit("Review SQLite providers after the dependency change")

    if staged.exists():
        shutil.rmtree(staged)
    shutil.copytree(source, staged)
    output = staged / "KotlinModules"
    archive("-d", output, maps)
    subprocess.run(["xcrun", "ranlib", output], check=True)
    remaining = objects.copy()
    remaining.remove(maps)
    if members(output) != remaining:
        raise SystemExit("Unexpected changes to the framework archive")
    replacement = products / ".MantisFrameworkLink"
    replacement.unlink(missing_ok=True)
    replacement.symlink_to(staged, target_is_directory=True)
    os.replace(replacement, link)
    print("Using the AndroidX FTS5 SQLite implementation for Room and MapLibre.")


if __name__ == "__main__":
    select(Path(os.environ["BUILT_PRODUCTS_DIR"]), Path(os.environ["DERIVED_FILE_DIR"]))
