# Snapbug — mobile SDK

[![CI](https://github.com/snapbug-ai/snapbug-mobile/actions/workflows/ci.yml/badge.svg)](https://github.com/snapbug-ai/snapbug-mobile/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Maven Central](https://img.shields.io/maven-central/v/ai.snapbug/snapbug.svg?label=maven%20central)](https://central.sonatype.com/artifact/ai.snapbug/snapbug)
[![CocoaPods](https://img.shields.io/cocoapods/v/Snapbug.svg)](https://cocoapods.org/pods/Snapbug)
[![pub.dev](https://img.shields.io/pub/v/snapbug_flutter.svg)](https://pub.dev/packages/snapbug_flutter)
[![npm](https://img.shields.io/npm/v/snapbug-react-native.svg)](https://www.npmjs.com/package/snapbug-react-native)

Snapbug is a debugging and bug-reporting tool for mobile teams. The SDK lives inside your
debug build: shake the phone (or hold the bubble) to capture a screenshot or a screen recording,
mark it up and send a report together with the network calls, logs, analytics events, crashes,
database and device info that led up to it. The same SDK streams that data live to the
[Snapbug desktop app](https://snapbug.ai) while you debug.

This repository holds everything that runs **on the device**, so you can read exactly what the
SDK collects and where it sends it:

| Path | What it is |
| --- | --- |
| [`SnapbugAndroid/`](SnapbugAndroid) | Kotlin Multiplatform SDK (Android, iOS, wasmJs) and its plugins, no-op twins and `snapbug-lite` |
| [`RecorderApp/`](RecorderApp) | Snapbug Recorder — a standalone Android/iOS app for recording bug reports over any app |
| [`SnapbugFlutter/`](SnapbugFlutter) | Flutter plugin (`snapbug_flutter`) |
| [`SnapbugReactNative/`](SnapbugReactNative) | React Native module (`snapbug-react-native`) |
| [`SnapbugDebugFeedbackSwift/`](SnapbugDebugFeedbackSwift) | Swift Package / CocoaPods wrapper (`import Snapbug`) |
| [`samples/`](samples) | Sample apps: Android, Kotlin/Wasm web, iOS (SwiftUI), React Native |
| [`scripts/build-xcframework.sh`](scripts/build-xcframework.sh) | Builds the iOS XCFramework for the Swift, Flutter and RN wrappers |

The desktop app and the Snapbug cloud are not part of this repository.

## Install

Android (`build.gradle.kts`):

```kotlin
dependencies {
    debugImplementation("ai.snapbug:snapbug:1.0.8")
    releaseImplementation("ai.snapbug:snapbug-no-op:1.0.8")
}
```

```kotlin
// In your launcher Activity's onCreate()
Snapbug.start(this)
```

iOS (CocoaPods; Swift Package Manager — see [`SnapbugDebugFeedbackSwift`](SnapbugDebugFeedbackSwift)):

```ruby
pod 'Snapbug', '~> 1.0.8'
```

```swift
import Snapbug

Snapbug.start()
```

Flutter (`pubspec.yaml`):

```yaml
dependencies:
  snapbug_flutter: ^1.0.4
```

React Native:

```sh
npm install snapbug-react-native
```

Every plugin is on by default; the `-no-op` artifacts keep the same API and do nothing, so a
release build ships none of the SDK. Full setup guides: <https://snapbug.ai/docs>.

## Where your data goes

- **Same network:** the SDK talks to the desktop app over a local WebSocket. Nothing leaves
  your network.
- **Remote session:** the phone and the desktop are paired by a room code and talk over a
  WebRTC data channel. The relay server only brokers the connection; when a direct path is
  impossible, traffic goes through a TURN server.
- **Update check:** the debug SDK reads `https://snapbug.ai/api/versions.json` to tell you
  when a newer SDK is out. It sends no app data.
- **`snapbug-lite` in release builds:** the report you send is uploaded over HTTPS to the
  Snapbug inbox (`https://license.snapbug.ai` unless you set your own `ai.snapbug.SERVER`).

The code for each path is in [`SnapbugAndroid/snapbug`](SnapbugAndroid/snapbug),
[`SnapbugAndroid/transport-webrtc`](SnapbugAndroid/transport-webrtc) and
[`SnapbugAndroid/snapbug-lite`](SnapbugAndroid/snapbug-lite).

## Build from source

```sh
cd SnapbugAndroid && ./gradlew build
cd SnapbugAndroid && ./gradlew test testAndroidHostTest jvmTest :snapbug:wasmJsBrowserTest
cd samples/android && ./gradlew installDebug
cd RecorderApp && ./gradlew :androidApp:installDebug
```

JDK 17+ and the Android SDK are required; iOS targets need macOS with Xcode.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Report security issues privately as described in
[SECURITY.md](SECURITY.md).

## License

[Apache License 2.0](LICENSE). Parts of the SDK are derived from
[Flocon](https://github.com/openflocon/Flocon) (MIT) — see [NOTICE.md](NOTICE.md).
