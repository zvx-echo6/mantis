#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
mode=${1:?Use kotlin, simulator, native-tests, native-radio, native-app, device or release}
root=${RUNNER_TEMP:-"$PWD/build/validation"}
mkdir -p "$root"
project=iosApp/module.xcodeproj
scheme=MANTIS
derived="$root/DerivedData-$mode"
result="$root/MANTIS.xcresult"

case "$mode" in
  kotlin)
    # Include KMP libraries that the application does not directly reference.
    ./kotlin show tasks > "$root/native-tasks"
    tasks=()
    while read -r kind task rest; do
      if [[ "$kind" == task && "$task" =~ ^:[A-Za-z0-9-]+:compileIos(Simulator)?Arm64(Test)?Debug$ ]]; then
        tasks+=("$task")
      fi
    done < "$root/native-tasks"
    for platform in IosArm64 IosSimulatorArm64; do
      grep -q "^task :iosApp:compile${platform}Debug " "$root/native-tasks"
      grep -q "^task :database:compile${platform}TestDebug " "$root/native-tasks"
    done
    ./kotlin task "${tasks[@]}"
    ./kotlin task :iosApp:check@aboutlibraries
    exit 0
    ;;
  native-tests|native-radio|native-app)
    test "$(uname -m)" = arm64
    radio=(ble network connections service)
    app=(navigation database map settings)
    case "$mode" in
      native-radio) suites=("${radio[@]}") ;;
      native-app) suites=("${app[@]}") ;;
      native-tests) suites=("${radio[@]}" "${app[@]}") ;;
    esac
    # Kotlin's standalone .kexe runner doesn't package the Compose bundle that Xcode installs.
    # Prepare the real simulator resources and put them next to each linked test executable.
    resources=build/tasks/_iosApp_prepareComposeResourcesForIosIosSimulatorArm64/merged/composeResources
    strings=org.meshtastic.core.resources/values/strings.common.cvr
    links=()
    for suite in "${suites[@]}"; do
      links+=(":$suite:linkIosSimulatorArm64TestDebug")
    done
    ./kotlin task :iosApp:prepareComposeResourcesForIosIosSimulatorArm64 "${links[@]}"
    test -s "$resources/$strings"
    status=0
    run_native_suite() {
      local task=":$1:testIosSimulatorArm64Debug"
      echo "Running $task"
      if ! ./kotlin task "$task"; then
        echo "::error::Failed $task" >&2
        status=1
      fi
    }

    for suite in "${suites[@]}"; do
      binary_dir="build/tasks/_${suite}_linkIosSimulatorArm64TestDebug"
      test -d "$binary_dir"
      bundle="$binary_dir/compose-resources"
      mkdir -p "$bundle"
      cp -R "$resources" "$bundle/"
      run_native_suite "$suite"
      cmp "$resources/$strings" "$bundle/composeResources/$strings"
    done
    # Generating IosBuildConfig relinks the app test executable and replaces its output directory.
    # These tests use bundle metadata fixtures only. Run them once without staging library resources.
    if [[ "$mode" != native-radio ]]; then
      run_native_suite iosApp
    fi
    exit "$status"
    ;;
  simulator|device|release) ;;
  *) echo "Unknown validation mode" >&2; exit 2 ;;
esac

test "$(uname -m)" = arm64
xcodebuild -version
plutil -lint iosApp/src/Info.plist iosApp/src/PrivacyInfo.xcprivacy "$project/project.pbxproj"
# A valid OpenStep plist can still refer to an object of the wrong Xcode class.
xcodebuild -list -project "$project" -disableAutomaticPackageResolution > "$root/xcode-targets-$mode"
grep -Eq '^[[:space:]]+MANTIS[[:space:]]*$' "$root/xcode-targets-$mode"
grep -Eq '^[[:space:]]+MantisUITests[[:space:]]*$' "$root/xcode-targets-$mode"
configuration=Debug
if [[ "$mode" == release ]]; then configuration=Release; fi
common=(-project "$project" -scheme "$scheme" -configuration "$configuration" -derivedDataPath "$derived")
if [[ "$mode" == device || "$mode" == release ]]; then
  if [[ "$mode" == release ]]; then
    scripts/ios/prepare-release.sh
    # Exercise the same scheme and archive as TestFlight without an identity, profile or upload.
    archive="$root/MANTIS-unsigned.xcarchive"
    action=(-archivePath "$archive" KOTLIN_CLI_WRAPPER_PATH="$PWD/scripts/ios/release-kotlin.py" archive)
    app="$archive/Products/Applications/MANTIS.app"
  else
    ./kotlin task :iosApp:preBuildIosAppIosArm64Debug
    action=(build)
    app="$derived/Build/Products/Debug-iphoneos/MANTIS.app"
  fi
  xcodebuild "${common[@]}" -sdk iphoneos -destination 'generic/platform=iOS' \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY= "${action[@]}"
  scripts/ios/verify-bundle.sh "$app" IOS
  test "$(plutil -extract MantisConfiguration raw -o - "$app/Info.plist")" = "$configuration"
  test ! -e "$app/embedded.mobileprovision"
  if codesign -dv "$app" 2>/dev/null; then
    echo 'The unsigned device job produced a signed app' >&2
    exit 1
  fi
  exit 0
fi

./kotlin task :iosApp:preBuildIosAppIosSimulatorArm64Debug
target=$(xcrun simctl list devices available --json | python3 -c '
import json, re, sys
devices=json.load(sys.stdin)["devices"]
candidates=[]
for runtime, group in devices.items():
    match=re.search(r"\.iOS-(\d+)(?:-(\d+))?",runtime)
    if not match or int(match[1])<18: continue
    for d in group:
        if d["name"].startswith("iPhone") and d["isAvailable"]:
            candidates.append((int(match[1]),int(match[2] or 0),"Pro Max" in d["name"],d["name"],d["deviceTypeIdentifier"],runtime))
if not candidates: sys.exit("No iOS 18 or newer iPhone simulator runtime on this runner")
print(*max(candidates)[-2:])
')
# A disposable simulator guarantees first-run state and keeps personal data out of demo evidence.
read -r device_type runtime <<< "$target"
device=$(xcrun simctl create "MANTIS-$$" "$device_type" "$runtime")
cleanup_simulator() {
  xcrun simctl shutdown "$device" >/dev/null 2>&1 || true
  xcrun simctl delete "$device"
}
trap cleanup_simulator EXIT
xcrun simctl bootstatus "$device" -b
sim=(-destination "platform=iOS Simulator,id=$device" -sdk iphonesimulator)
xcodebuild "${common[@]}" "${sim[@]}" build-for-testing
app="$derived/Build/Products/Debug-iphonesimulator/MANTIS.app"
scripts/ios/verify-bundle.sh "$app" IOSSIMULATOR
test_status=0
if ! xcodebuild "${common[@]}" "${sim[@]}" -resultBundlePath "$result" \
  -parallel-testing-enabled NO -only-testing:MantisUITests test-without-building; then
  # Keep the crash context for the empty simulator without exporting the full test logs.
  xcrun simctl spawn "$device" log show --last 3m --style compact \
    --predicate 'process == "MANTIS" AND (eventMessage CONTAINS "Exception" OR eventMessage CONTAINS "kfun:")' \
    | tail -70 | cut -c1-400 || true
  test_status=1
fi
# Export only the named first-launch and demo screenshots. No logs, result bundles or app binaries leave this runner.
xcrun xcresulttool export attachments --path "$result" --output-path "$root/attachments"
python3 scripts/ios/demo-screenshots.py "$root/attachments" "$root/demo-screenshots"
exit "$test_status"
