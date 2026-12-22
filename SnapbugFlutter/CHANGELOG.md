## 1.0.20

- No plugin changes: version follows the shared Snapbug 1.0.20 (SDK: the shake menu comes back
  after Connect and shows a red dot while offline, Disconnect is visible in the notification,
  Ask AI no longer asks for a QA/PM/Owner role).

## 1.0.19

- No plugin changes: version follows the shared Snapbug 1.0.19 (desktop: onboarding shows that a
  repository already keeps Snapbug settings in .snapbug/).

## 1.0.18

- No plugin changes: version follows the shared Snapbug 1.0.18 (SDK: Connect to the desktop right
  from the shake menu while the phone is not connected).

## 1.0.17

- No plugin changes: version follows the shared Snapbug 1.0.17 (SDK: hold the bubble to record the
  screen, one video path through the report sheet, report type Bug / Idea, project picked on the phone).

## 1.0.16

- No plugin changes: version follows the shared Snapbug 1.0.16 (desktop and CLI release; the SDK
  itself is unchanged).

## 1.0.15

- No plugin changes: version follows the shared Snapbug 1.0.15 (SDK: secrets in network capture
  are masked on the device, including requests logged by the Dio interceptor).

## 1.0.14

- No plugin changes: version follows the shared Snapbug 1.0.14 (iOS SDK: the keyboard no longer
  covers the connect-code dialog, the Ask AI input or the video report description).

## 1.0.13

- No plugin changes: version follows the shared Snapbug 1.0.13 (SDK: start or dismiss a fix
  run from the phone, answer options stacked vertically with wrapping text, a hint when a run
  stops on a broken project command).

## 1.0.12

- No plugin changes: version follows the shared Snapbug 1.0.12 (Android SDK fix: a failed
  WebRTC send no longer crashes the host app).

## 1.0.11

- No plugin changes: version follows the shared Snapbug 1.0.11 (desktop release).

## 1.0.10

- No plugin changes: version follows the shared Snapbug 1.0.10 (Android SDK fixes: screen
  recording survives a repeated `start()`, R8 keep rules ship in the AARs).

## 1.0.9

- No plugin changes: version follows the shared Snapbug 1.0.9 (desktop + CLI release). Still
  brings Snapbug SDK 1.0.8.

## 1.0.8

- Version follows the shared Snapbug 1.0.8. Brings Snapbug SDK 1.0.8.

## 1.0.7

- Version follows the shared Snapbug 1.0.7 (Maven Central-only SDK release).

## 1.0.6

- No plugin changes: version follows the shared Snapbug 1.0.6 (desktop release with the Inbox
  board). Still brings Snapbug SDK 1.0.4.

## 1.0.5

- No plugin changes: version follows the shared Snapbug 1.0.5 (desktop release with the company
  lobby — «Устройства компании»). Still brings Snapbug SDK 1.0.4.

## 1.0.4

- `Snapbug.start(projectKey: 'sb_pub_…')`: with your company's project key the phone joins the
  company lobby by itself and connects to whichever desktop takes it — no QR or six-digit code.
  Without a key nothing changes; a manual QR / code pairing always wins over the lobby.
- Brings Snapbug SDK 1.0.4.

## 1.0.3

- No plugin changes: version follows the shared Snapbug 1.0.3 (desktop + CLI release with the
  first-launch onboarding fix). Still brings Snapbug SDK 1.0.2.

## 1.0.2

- Brings Snapbug SDK 1.0.2 (Android `ai.snapbug:snapbug` / `snapbug-no-op`, iOS pod `Snapbug`).
  Debug builds no longer need a `network_security_config.xml` of your own — SDK 0.1.1 referenced
  one without shipping it and the Android debug build failed with
  `resource xml/network_security_config ... not found`. Delete the file if you added it only for that.
- Analytics events no longer collapse into a single row in the inspector: each send now carries
  its own id and timestamp.
- Version jumps from 0.1.1 to 1.0.2: every Snapbug component (SDK, Flutter, React Native, desktop)
  now shares one version number.

## 0.1.1

- `Snapbug.start()` now boots the native SDK itself. No Kotlin in `MainActivity` and no Swift in
  `AppDelegate` — the plugin does it. Apps that already start the SDK natively (to declare their
  own deep links, say) keep working: `Snapbug.start()` sees the running SDK and only attaches the
  Dart plugins.
- `Snapbug.start()` takes the native settings directly: `serverHost`, `enabled`, `appVersion`,
  `overlay`, `collectTimeline`, `timelineMaxEvents`, `timelineMaxAgeSeconds`, `catchFatalErrors`,
  `registerHomeScreenShortcut`.
- `overlay` and `registerHomeScreenShortcut` are Android-only and documented as such — iOS has no
  overlay mode to pick, and its quick action is registered by the native SDK.
- iOS release builds can now link `Snapbug-no-op`, the inert twin of the `Snapbug` pod. Declare
  both in your `ios/Podfile` with `:configurations` and App Store builds ship neither the inspector
  nor the overlay.

## 0.1.0

- Initial release of the Snapbug Flutter SDK.
- `Snapbug.start()` / `Snapbug.stop()` lifecycle management.
- `SnapbugNetwork` plugin for HTTP request/response inspection.
- `SnapbugDioInterceptor` with configurable body logging, max body size truncation, and image detection.
- `SnapbugNetwork.logRequest()` and `logResponse()` for manual HTTP logging without Dio.
- `SnapbugCrashReporter` plugin with automatic capture of Flutter framework errors, uncaught platform errors, and isolate errors.
- `SnapbugAnalytics` plugin with `AnalyticsBuilder` for logging events to named analytics tables.
- `Snapbug.updateServerHost()` to connect to a custom Desktop host.
- `Snapbug.getPlugin<T>()` to retrieve registered plugin instances by type.
- Plugin architecture with `SnapbugFlutterPlugin` base class.
- Native bridge via method channel (Android and iOS).
