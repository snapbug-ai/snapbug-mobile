# Snapbug — mobile SDK

[![CI](https://github.com/snapbug-ai/snapbug-mobile/actions/workflows/ci.yml/badge.svg)](https://github.com/snapbug-ai/snapbug-mobile/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Maven Central](https://img.shields.io/maven-central/v/ai.snapbug/snapbug.svg?label=maven%20central)](https://central.sonatype.com/artifact/ai.snapbug/snapbug)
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
| [`SnapbugDebugFeedbackSwift/`](SnapbugDebugFeedbackSwift) | Swift Package wrapper (`import Snapbug`) |
| [`samples/`](samples) | Sample apps: Android, Kotlin/Wasm web, iOS (SwiftUI), React Native |
| [`scripts/build-xcframework.sh`](scripts/build-xcframework.sh) | Builds the iOS XCFramework for the Swift, Flutter and RN wrappers |

The desktop app and the Snapbug cloud are not part of this repository.

## Install

Android (`build.gradle.kts`):

```kotlin
dependencies {
    debugImplementation("ai.snapbug:snapbug:1.0.20")
    releaseImplementation("ai.snapbug:snapbug-no-op:1.0.20")
}
```

```kotlin
// In your launcher Activity's onCreate()
Snapbug.start(this)
```

iOS (Swift Package Manager; CocoaPods trunk became read-only on December 2, 2026, so the pods are frozen at 1.0.8):

```swift
.package(url: "https://github.com/snapbug-ai/snapbug-ios", from: "1.0.20")
```

```swift
import Snapbug

Snapbug.start()
```

Flutter (`pubspec.yaml`):

```yaml
dependencies:
  snapbug_flutter: ^1.0.11
```

React Native:

```sh
npm install snapbug-react-native
```

Every plugin is on by default; the `-no-op` artifacts keep the same API and do nothing, so a
release build ships none of the SDK. Full setup guides: <https://snapbug.ai/docs>.

## Where your data goes

- **Debug builds:** the phone and the desktop app pair by a room code on the Snapbug relay
  (`license.snapbug.ai`, TLS). On Android (`ai.snapbug:snapbug`) the data then goes over a
  direct WebRTC data channel, encrypted end to end (DTLS); the relay only sets up the
  connection, and Cloudflare TURN carries the encrypted channel when no direct route exists.
  On iOS and web, and on any platform while the direct channel is down, the data goes through
  the relay, which forwards it in memory and does not store it. This path is encrypted with TLS
  to the relay, not end to end: the relay process sees the messages while it forwards them.
  If that is not acceptable, run the relay yourself (see below).
- **Release builds:** the `-no-op` artifacts do nothing. `snapbug-lite` uploads a report only
  when the user taps Send — screenshot, description and device info, no logs or network
  calls — to the Snapbug inbox (`https://license.snapbug.ai` unless you set your own
  `ai.snapbug.SERVER`); it is deleted once your desktop app downloads it, or after 30 days.

The full picture, including what the relay sees: <https://snapbug.ai/docs/data-flow>. The code
for each path is in [`SnapbugAndroid/snapbug`](SnapbugAndroid/snapbug),
[`SnapbugAndroid/transport-webrtc`](SnapbugAndroid/transport-webrtc) and
[`SnapbugAndroid/snapbug-lite`](SnapbugAndroid/snapbug-lite).

## Masking secrets before they leave the device

The SDK masks network data on the phone, before it is sent anywhere. It is on by default and
covers every network source: the OkHttp, Ktor, Apollo and gRPC integrations, and the calls the
iOS, Flutter and React Native layers forward.

- Headers: `Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`,
  `X-Auth-Token`, `X-Access-Token`, `X-Refresh-Token`.
- JSON fields, form fields and URL query parameters: `password`, `passwd`, `passphrase`,
  `secret`, `clientSecret`, `token`, `accessToken`, `refreshToken`, `idToken`, `sessionToken`,
  `authToken`, `apiKey`, `privateKey`, `mnemonic`, `seedPhrase`, `authorization`, `otp`, `cvv`,
  `cvc`. Names match ignoring case, `_` and `-`, so `accessToken` also covers `access_token`.

On Android you add your own names (the rules are in
[`NetworkRedactor.kt`](SnapbugAndroid/snapbug/src/commonMain/kotlin/io/snapbug/sdk/network/core/NetworkRedactor.kt)):

```kotlin
Snapbug.start(this) {
    network {
        redactHeaders += "X-Client-Secret"
        redactFields += "pinCode"
    }
}
```

Masking covers network data. Logs, the database and files are not masked: turn off the
plugins you do not want to send.

## Turning plugins off

Every plugin is on by default and each one can be switched off on its own:

```kotlin
Snapbug.start(this) {
    database = false
    logs = false
    files = false
    preferences = false
}
```

The full list is in [`SnapbugStart.kt`](SnapbugAndroid/snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt):
`analytics`, `crashReporter`, `device`, `network`, `debugFeedback`, `deeplinks`, `database`,
`logs`, `files`, `preferences`, `dashboard`, `performance`.

## Running inside your own network

Snapbug can run entirely on your own servers, so debug data never reaches `license.snapbug.ai`.
The desktop service and the relay ship as Docker Compose, with sign-in through your SSO
(OpenID Connect, for example Okta). Ask for it at [hello@snapbug.ai](mailto:hello@snapbug.ai).

Point the SDK at your relay:

- Android: `<meta-data android:name="ai.snapbug.RELAY" android:value="snapbug.corp.example:443" />`
  in the manifest, or `ownRelayHost = "snapbug.corp.example:443"` in `Snapbug.start`.
- iOS (Swift package): `ownRelayHost` in the `Snapbug` config.
- Release reports from `snapbug-lite`: `ai.snapbug.SERVER` with your server's address.

A typed room code and the project lobby then go only to your relay. The relay and the desktop
app are closed source; the SDK code that decides where data goes is here, in
[`SnapbugAndroid/snapbug`](SnapbugAndroid/snapbug) and
[`SnapbugAndroid/snapbug-all`](SnapbugAndroid/snapbug-all).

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
