// swift-tools-version: 5.9
import PackageDescription
import Foundation

// Which SnapbugSDK binary this package links is chosen by SNAPBUG_SDK_SOURCE:
//
//   unset / "local"  SnapbugSDK.xcframework sitting next to this file, produced by
//                    ./scripts/build-xcframework.sh. The default, and what you want
//                    while developing — it links your working tree.
//   "release"        the XCFramework published to GitHub Releases. Use it to check
//                    that what users actually download works; nothing else in this
//                    repository exercises the published artifact.
//   "lite"           lite/SnapbugSDK.xcframework from ./scripts/build-xcframework.sh --lite,
//                    plus the SNAPBUG_LITE condition: the release reporter (shake → report
//                    sheet → cloud inbox) that the Snapbug-lite pod ships.
//
// Xcode reads this variable when it *resolves* packages, not when it runs the app,
// so setting it in a scheme has no effect. Launch Xcode from a shell that has it:
//
//     SNAPBUG_SDK_SOURCE=release open samples/ios-swift/SampleApp.xcodeproj
//
// After switching, reset the package cache (File ▸ Packages ▸ Reset Package Caches),
// or Xcode keeps the binary it resolved last time. On the command line
// `swift package` and `xcodebuild` pick the variable up directly.
//
// releaseChecksum must match the archive at releaseVersion. Zipping is not
// reproducible, so it cannot be recovered by rebuilding — take it from the release
// notes publish_ios.yml writes, or run `swift package compute-checksum` on the
// downloaded asset. The same pair is duplicated in the public snapbug-ai/snapbug-ios
// package; bump both together.
let releaseVersion = "1.0.10"
let releaseChecksum = "f48c750aa5874a697147f0291c5b40a58026dbe025e6407a4fefb825632597a3"

let sdkSource = ProcessInfo.processInfo.environment["SNAPBUG_SDK_SOURCE"]
let useLite = sdkSource == "lite"

let sdk: Target = switch sdkSource {
case "release":
    .binaryTarget(
        name: "SnapbugSDK",
        url: "https://github.com/snapbug-ai/releases/releases/download/ios-\(releaseVersion)/SnapbugSDK.xcframework.zip",
        checksum: releaseChecksum
    )
case "lite":
    .binaryTarget(name: "SnapbugSDK", path: "lite/SnapbugSDK.xcframework")
default:
    .binaryTarget(name: "SnapbugSDK", path: "SnapbugSDK.xcframework")
}

let package = Package(
    name: "Snapbug",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "Snapbug", targets: ["Snapbug"]),
    ],
    targets: [
        .target(
            name: "Snapbug",
            dependencies: [.target(name: "SnapbugSDK")],
            path: "Sources/Snapbug",
            swiftSettings: useLite ? [.define("SNAPBUG_LITE")] : []
        ),
        sdk,
    ]
)
