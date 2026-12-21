#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
# The optimizer builds a whole-program graph. Start it in a fresh JVM after compiling the libraries.
./kotlin task :iosApp:compileIosArm64Release
# Toolchain 0.15.0 launches the native compiler in a child JVM with its own -Xmx3G.
# Scope the HotSpot override to the framework task, including its compiler process.
_JAVA_OPTIONS='-Xmx8192m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC' \
  ./kotlin task :iosApp:preBuildIosAppIosArm64Release
