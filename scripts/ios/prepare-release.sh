#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
# The optimizer builds a whole-program graph. Start it in a fresh JVM after compiling the libraries.
./kotlin task :iosApp:compileIosArm64Release
# Limit parallelism and keep the larger heap ceiling local to the optimized framework link.
KOTLIN_CLI_JAVA_OPTIONS='-Xmx8192m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC' \
  ./kotlin task :iosApp:preBuildIosAppIosArm64Release
