#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Hand the device Release prebuild to the Kotlin Toolchain's managed Xcode phase."""

import json
import os
import sys
from pathlib import Path

if sys.argv[1:] != ["tool", "xcode-integration"]:
    raise SystemExit("Expected the Kotlin Xcode integration phase")
if os.environ.get("CONFIGURATION") != "Release" or os.environ.get("PLATFORM_NAME") != "iphoneos":
    raise SystemExit("Expected an iPhone Release archive")

root = Path(__file__).resolve().parents[2]
tasks = root / "build" / "tasks"
framework = tasks / "_iosApp_frameworkIosArm64Release" / "KotlinModules.framework"
resources = tasks / "_iosApp_prepareComposeResourcesForIosIosArm64" / "merged"
strings = resources / "composeResources" / "org.meshtastic.core.resources" / "values" / "strings.common.cvr"
for path in (framework / "KotlinModules", strings):
    if not path.is_file() or not path.stat().st_size:
        raise SystemExit(f"Missing device Release prebuild output: {path.name}")

# Toolchain 0.15.0 uses this IosPreBuildTask.Result when it launches xcodebuild itself.
# Let it publish the framework and Compose assets without re-running the native optimizer.
os.environ["AMPER_XCI_INFO_JSON"] = json.dumps(
    {"appFrameworkPath": str(framework), "composeResourcesDirectoryPath": str(resources)}
)
print("Using the prebuilt iPhone Release framework and Compose resources.", flush=True)
wrapper = str(root / "kotlin")
os.execv(wrapper, [wrapper, *sys.argv[1:]])
