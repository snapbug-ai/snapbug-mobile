#!/usr/bin/env bash
# Builds SnapbugSDK.xcframework from the working tree and drops it next to Package.swift,
# which is where the default (SNAPBUG_SDK_SOURCE unset / "local") binary target looks.
#
# Package.swift has always pointed at this script, but it did not exist — and the command
# the repo documented (`:snapbug:assembleXCFramework`) is not a real task: `:snapbug`
# declares plain iosArm64/iosSimulatorArm64 targets and no XCFramework at all. The single
# umbrella framework is assembled by `:snapbug`, the same task publish_ios.yml runs.
#
#   ./scripts/build-xcframework.sh          # debug (default) — fast, use while developing
#   ./scripts/build-xcframework.sh release   # what publish_ios.yml ships
set -euo pipefail

CONFIG="${1:-debug}"
case "$CONFIG" in
  debug)   TASK=":snapbug:assembleSnapbugSDKDebugXCFramework" ;;
  release) TASK=":snapbug:assembleSnapbugSDKReleaseXCFramework" ;;
  *) echo "usage: $0 [debug|release]" >&2; exit 1 ;;
esac

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
BUILT="$REPO/SnapbugAndroid/snapbug/build/XCFrameworks/$CONFIG/SnapbugSDK.xcframework"

echo "==> $TASK"
(cd "$REPO/SnapbugAndroid" && ./gradlew "$TASK")

[ -d "$BUILT" ] || { echo "build succeeded but $BUILT is missing" >&2; exit 1; }

echo "==> installing into $HERE"
# Replace rather than merge: a stale slice left behind links fine and fails at runtime.
rm -rf "$HERE/SnapbugSDK.xcframework"
cp -R "$BUILT" "$HERE/SnapbugSDK.xcframework"

echo "==> done ($CONFIG)"
echo "    Xcode caches resolved binary targets — after switching configuration run"
echo "    File ▸ Packages ▸ Reset Package Caches, or delete DerivedData."
