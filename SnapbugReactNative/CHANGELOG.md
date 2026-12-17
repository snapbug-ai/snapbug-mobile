# Changelog

All notable changes to the Snapbug React Native SDK will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.11] - 2026-12-10

### Changed
- Brings Snapbug SDK 1.0.10 on Android (`ai.snapbug:snapbug` / `snapbug-no-op`): screen recording
  survives a repeated `start()`, and the R8 keep rules ship inside the AARs, so release builds with
  minification need no extra ProGuard rules.
- iOS still resolves the `Snapbug` pod `~> 1.0.8`: CocoaPods trunk is read-only, so newer iOS SDK
  releases ship through Swift Package Manager only.
- No JS API changes since 1.0.5. Versions 1.0.6 to 1.0.10 were never published to npm; their
  changes ship here.

## [1.0.5] - 2026-11-24

### Added
- `Snapbug.start({ projectKey: 'sb_pub_…' })`: with your company's project key the phone joins the
  company lobby by itself and connects to whichever desktop takes it — no QR or six-digit code.
  Without a key nothing changes; a manual QR / code pairing always wins over the lobby.

### Changed
- Brings Snapbug SDK 1.0.4.

## [1.0.2] - 2026-11-23

### Changed
- Brings Snapbug SDK 1.0.2 (Android `ai.snapbug:snapbug` / `snapbug-no-op`, iOS pod `Snapbug`).
  Debug builds no longer need a `network_security_config.xml` of your own — SDK 0.1.1 referenced
  one without shipping it and the Android debug build failed with
  `resource xml/network_security_config ... not found`. Delete the file if you added it only for that.
- Version jumps from 0.1.0 to 1.0.2: every Snapbug component (SDK, Flutter, React Native, desktop)
  now shares one version number. 0.1.1 below was never published to npm; its changes ship in 1.0.2.

### Fixed
- Analytics events no longer collapse into a single row in the inspector: each send now carries
  its own id and timestamp.

## [0.1.1] - 2026-07-28

### Added
- `Snapbug.start()` now boots the native SDK itself. No Kotlin in `MainActivity` and no Swift in
  `AppDelegate` — the module does it. Apps that already start the SDK natively (to declare their
  own deep links, say) keep working: `Snapbug.start()` sees the running SDK and only attaches the
  JS plugins.
- `Snapbug.start(config)` takes the native settings directly: `serverHost`, `enabled`, `appVersion`,
  `overlay`, `collectTimeline`, `timelineMaxEvents`, `timelineMaxAgeSeconds`, `catchFatalErrors`,
  `registerHomeScreenShortcut`.
- iOS release builds can now link `Snapbug-no-op`, the inert twin of the `Snapbug` pod. Declare
  both in your `ios/Podfile` with `:configurations` and App Store builds ship neither the inspector
  nor the overlay.

### Changed
- `overlay` and `registerHomeScreenShortcut` are Android-only and documented as such — iOS has no
  overlay mode to pick, and its quick action is registered by the native SDK.

## [0.1.0] - 2026

### Added
- Initial release of the Snapbug React Native SDK
- `Snapbug.start()` / `Snapbug.stop()` lifecycle management
- `SnapbugNetwork` plugin for HTTP request/response logging
- `patchFetch()` / `unpatchFetch()` for automatic global fetch interception
- Manual `logRequest()` / `logResponse()` methods on `SnapbugNetwork`
- `SnapbugCrashReporter` plugin with automatic uncaught JS exception capture
- `catchFatalErrors` option to catch fatal errors via React Native's global error handler
- `SnapbugCrashReporter.reportError()` static method for manual error reporting
- `SnapbugAnalytics` plugin with `AnalyticsBuilder` for forwarding analytics events
- `Snapbug.analytics(tableId)` convenience method for building analytics events
- `Snapbug.getPlugin()` to retrieve registered plugin instances by class
- `Snapbug.updateServerHost()` to change the Desktop server address at runtime
- TurboModule-based native bridge for Android
- iOS support via vendored XCFramework (podspec)
- WebSocket communication with Snapbug Desktop (port 9023)
- `SnapbugPlugin` base class for building custom plugins

[0.1.0]: https://github.com/snapbug-ai/releases/releases/tag/v0.1.0
