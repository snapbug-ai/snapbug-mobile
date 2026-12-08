#!/bin/bash
# SPDX-License-Identifier: Apache-2.0 (open source in snapbug-ai/snapbug-mobile)
# Builds the SnapbugSDK XCFramework and copies it to SPM, Flutter, and React Native.
#
# Usage:
#   ./scripts/build-xcframework.sh          # build + copy locally
#   ./scripts/build-xcframework.sh --zip    # also create ZIP + checksum for release
#   ./scripts/build-xcframework.sh --lite   # only the Snapbug-lite framework, into
#                                           # SnapbugDebugFeedbackSwift/lite/ (SPM SNAPBUG_SDK_SOURCE=lite)
#
# The copies are only picked up when the consumer is told to use a local SDK:
#   SPM      SNAPBUG_SDK_SOURCE=release  -> published binaryTarget, otherwise local path
#   Flutter  SNAPBUG_SDK_SOURCE=local    -> vendored framework, otherwise the Snapbug pod
#   RN       SNAPBUG_SDK_SOURCE=local    -> vendored framework, otherwise the Snapbug pod
# The default differs on purpose: SPM resolves from a checked-out repo where the local
# framework is present, while the pub.dev/npm packages ship without it.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"
SDK_DIR="$ROOT_DIR/SnapbugAndroid"
SPM_DIR="$ROOT_DIR/SnapbugDebugFeedbackSwift"
FLUTTER_DIR="$ROOT_DIR/SnapbugFlutter/ios/Frameworks"
RN_DIR="$ROOT_DIR/SnapbugReactNative/ios/Frameworks"

if [ "${1:-}" = "--lite" ]; then
    echo "Building the Snapbug-lite XCFramework..."
    cd "$SDK_DIR"
    ./gradlew :snapbug-lite:assembleSnapbugSDKReleaseXCFramework
    mkdir -p "$SPM_DIR/lite"
    rm -rf "$SPM_DIR/lite/SnapbugSDK.xcframework"
    cp -R "$SDK_DIR/snapbug-lite/build/XCFrameworks/release/SnapbugSDK.xcframework" "$SPM_DIR/lite/"
    echo "Copied to $SPM_DIR/lite/ — build with SNAPBUG_SDK_SOURCE=lite."
    exit 0
fi

echo "Building XCFramework..."
cd "$SDK_DIR"
./gradlew :snapbug:assembleSnapbugSDKReleaseXCFramework

XCF_SRC="$SDK_DIR/snapbug/build/XCFrameworks/release/SnapbugSDK.xcframework"

if [ ! -d "$XCF_SRC" ]; then
    echo "ERROR: XCFramework not found at $XCF_SRC"
    exit 1
fi

# Copy to SPM package
echo "Copying to SPM package..."
rm -rf "$SPM_DIR/SnapbugSDK.xcframework"
cp -R "$XCF_SRC" "$SPM_DIR/SnapbugSDK.xcframework"

# Copy to Flutter
echo "Copying to Flutter..."
mkdir -p "$FLUTTER_DIR"
rm -rf "$FLUTTER_DIR/SnapbugSDK.xcframework"
cp -R "$XCF_SRC" "$FLUTTER_DIR/"

# Copy to React Native
echo "Copying to React Native..."
mkdir -p "$RN_DIR"
rm -rf "$RN_DIR/SnapbugSDK.xcframework"
cp -R "$XCF_SRC" "$RN_DIR/"

echo "XCFramework copied to SPM, Flutter, and React Native."

# Optional: create ZIP for GitHub Releases / CocoaPods
if [ "${1:-}" = "--zip" ]; then
    ZIP_NAME="SnapbugSDK.xcframework.zip"
    echo "Creating ZIP..."
    cd "$SPM_DIR"
    zip -r -y "$ZIP_NAME" "SnapbugSDK.xcframework"
    CHECKSUM=$(swift package compute-checksum "$ZIP_NAME")
    echo ""
    echo "ZIP: $SPM_DIR/$ZIP_NAME"
    echo "Checksum: $CHECKSUM"
    echo ""
    echo "Update Package.swift binaryTarget checksum to: $CHECKSUM"
fi
