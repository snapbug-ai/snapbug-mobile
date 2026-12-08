# Changelog

All notable changes to the Snapbug Android SDK are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026

### Added
- Core WebSocket connection to Snapbug Desktop (port 9023)
- HTTP file upload channel (port 9024)
- Plugin architecture with `SnapbugPlugin` interface and `SnapbugPluginFactory` with Ktor-style `install` DSL
- `startSnapbug` DSL for SDK initialization
- Automatic reconnection with configurable server host
- **Network** — OkHttp interceptor, Ktor interceptor, network core module
- **Database** — Room and Room 3 (KMP-compatible) live database inspection
- **Analytics** — monitor analytics events from any provider with named sources
- **Deeplinks** — register deep link patterns with parameters and autocomplete
- **SharedPreferences** — view and edit all SharedPreferences files in real time
- **DataStore** — inspect and edit Jetpack DataStore preferences
- **Files** — browse the app's internal file system from Desktop
- **Images** — flag network responses as images for preview in Desktop
- **Crash Reporter** — catch fatal and non-fatal exceptions
- **Device** — view device info (model, OS version, screen density, language)
- **Debug Feedback** — in-app bug reporting overlay with screenshot annotations and screen name tracking
- **Dashboard** — build custom dashboards with reactive sections, forms, markdown, HTML, and JSON views
- **Tables** — log structured key-value data as custom named tables
- **gRPC interceptor** — capture and inspect gRPC calls
- **No-op modules** — every plugin ships a `-no-op` variant for release builds
- **Bridge API** — `sendPluginMessage`, `addBridgeMessageListener`, `addBridgeConnectionListener` for Flutter/React Native integration
- **Dynamic server host** — `updateServerHost()` to change Desktop connection target at runtime
- **Version update notifications** — SDK notifies when a newer version is available
- Kotlin Multiplatform: `commonMain`, `androidMain`, `jvmMain`, `iosMain`, `wasmJs`
- iOS targets: `iosArm64` and `iosSimulatorArm64`
- Published to Maven Central under `ai.snapbug` group
