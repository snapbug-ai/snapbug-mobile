import Foundation

#if canImport(UIKit)
import UIKit
#endif

#if canImport(SnapbugSDK)
@_exported import SnapbugSDK

// MARK: - SnapbugSDKHelper (Recommended API)

/// Simplified static API for initializing the full Snapbug SDK + debug overlay in one call.
///
/// Usage:
/// ```swift
/// import Snapbug
///
/// // One-liner (installs all plugins + starts overlay)
/// Snapbug.start()
///
/// // With config
/// Snapbug.start(config: .init(
///     appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String
/// ))
///
/// // With server host for physical device testing
/// Snapbug.start(config: .init(
///     serverHost: "192.168.1.42",
///     screenNameProvider: { MyRouter.currentScreen }
/// ))
/// ```
public enum Snapbug {

    /// Configuration for the Snapbug SDK and debug feedback overlay.
    public struct Config {
        /// Host of the Snapbug Desktop app. Use your Mac's LAN IP for physical devices,
        /// or `nil` / `"localhost"` for simulators.
        public var serverHost: String?
        /// Project key (`sb_pub_…`, from the desktop's project settings — the same key as the
        /// release inbox). With it the phone joins its project's lobby and connects to whichever
        /// desktop claimed it, without QR or code. `nil` — pairing as before.
        public var projectKey: String?
        /// Your organization's own relay (self-hosted Snapbug, e.g. `"snapbug.corp.example:443"`).
        /// A typed room code and the project lobby then go only there, never to the public
        /// `license.snapbug.ai`; a scanned QR code still connects wherever it points.
        public var ownRelayHost: String?
        public var enabled: Bool
        public var screenNameProvider: (() -> String?)?
        public var collectTimeline: Bool
        public var timelineMaxEvents: Int
        public var timelineMaxAgeSeconds: Int
        public var appVersion: String?
        /// Whether to install the crash reporter with `catchFatalErrors = true`.
        public var catchFatalErrors: Bool
        /// Register a Home Screen quick action ("Snapbug") that opens the report sheet
        /// on long-press of the app icon. Appended to any existing shortcut items.
        public var registerHomeScreenShortcut: Bool
        /// Whether shaking the device raises the overlay and opens the report. While shake
        /// works (allowed here, toggle on, accelerometer present) the bubble stays hidden
        /// at start until the first shake; without it the bubble shows at start.
        public var shakeToOpen: Bool
        /// How hard the device must be shaken. `.low` is the most demanding.
        public var shakeSensitivity: ShakeSensitivity

        public init(
            serverHost: String? = nil,
            projectKey: String? = nil,
            ownRelayHost: String? = nil,
            enabled: Bool = true,
            screenNameProvider: (() -> String?)? = nil,
            collectTimeline: Bool = true,
            timelineMaxEvents: Int = 200,
            timelineMaxAgeSeconds: Int = 60,
            appVersion: String? = nil,
            catchFatalErrors: Bool = true,
            registerHomeScreenShortcut: Bool = true,
            shakeToOpen: Bool = true,
            shakeSensitivity: ShakeSensitivity = .medium
        ) {
            self.serverHost = serverHost
            self.projectKey = projectKey
            self.ownRelayHost = ownRelayHost
            self.enabled = enabled
            self.screenNameProvider = screenNameProvider
            self.collectTimeline = collectTimeline
            self.timelineMaxEvents = timelineMaxEvents
            self.timelineMaxAgeSeconds = timelineMaxAgeSeconds
            self.appVersion = appVersion
            self.catchFatalErrors = catchFatalErrors
            self.registerHomeScreenShortcut = registerHomeScreenShortcut
            self.shakeToOpen = shakeToOpen
            self.shakeSensitivity = shakeSensitivity
        }
    }

    /// Initialize the Snapbug SDK with all plugins and start the debug feedback overlay.
    ///
    /// Call this once in `init()` of your `App` struct or in `application(_:didFinishLaunchingWithOptions:)`.
    /// This performs two steps:
    /// 1. Calls `SnapbugConfigurationKt.startSnapbug(...)` installing DebugFeedback, Analytics,
    ///    CrashReporter, Device, Network, and Logs plugins.
    /// 2. Calls `SnapbugDebugFeedbackIos.shared.start(config:)` to attach the overlay.
    @MainActor
    public static func start(config: Config = Config()) {
        #if SNAPBUG_LITE
        // Snapbug-lite (release): no inspector, no overlay, no debug-menu shortcut — only the
        // shake → report sheet → cloud inbox path, all of it in the lite framework's Kotlin
        // (the same SnapbugDebugFeedbackIos entry a Compose Multiplatform app calls). The key is
        // Info.plist SnapbugKey; config.projectKey stands in when the plist has none.
        let info = Bundle.main.infoDictionary ?? [:]
        if config.enabled, info["SnapbugKey"] == nil, let key = config.projectKey {
            _ = SnapbugLiteIos.shared.start(ingestKey: key, serverUrl: info["SnapbugServer"] as? String)
        }
        SnapbugDebugFeedbackIos.shared.start(config: debugFeedbackConfig(config))
        #else
        // Step 1: Initialize the core SDK with all plugins
        SnapbugConfigurationKt.startSnapbug(
            context: SnapbugContext(),
            block: { sdkConfig in
                if let host = config.serverHost {
                    sdkConfig.serverHost = host
                }
                sdkConfig.projectKey = config.projectKey
                sdkConfig.ownRelayHost = config.ownRelayHost

                sdkConfig.install(factory: SnapbugDebugFeedback.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugAnalytics.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugCrashReporter.shared, configure: { c in
                    let crashConfig = c as! SnapbugCrashReporterConfig
                    crashConfig.catchFatalErrors = config.catchFatalErrors
                })
                sdkConfig.install(factory: SnapbugDevice.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugNetwork.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugLogs.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugPerformance.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugFiles.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugPreferences.shared, configure: { _ in })
                sdkConfig.install(factory: SnapbugDashboard.shared, configure: { _ in })
            }
        )

        // Step 2: Start the debug feedback overlay
        SnapbugDebugFeedbackIos.shared.start(config: debugFeedbackConfig(config))

        // start() usually runs inside SwiftUI's App.init(), i.e. before the app finishes
        // launching. Assigning UIApplication.shared.shortcutItems that early is silently
        // dropped by UIKit, so the "Snapbug" quick action never appears. Defer the write to
        // the next main-runloop turn — by then didFinishLaunching has run and SpringBoard
        // picks the item up. Idempotent, so a later re-run is harmless.
        let shouldRegister = config.enabled && config.registerHomeScreenShortcut
        DispatchQueue.main.async {
            if shouldRegister {
                registerHomeScreenShortcut()
            } else {
                unregisterHomeScreenShortcut()
            }
        }
        #endif
    }

    /// Lets the user report a problem from your own UI (a "Report a bug" button). Snapbug-lite:
    /// screenshot → report sheet → your project's cloud inbox. Full SDK: screenshot → report sheet
    /// (the same as a bubble tap).
    /// No-op build: does nothing.
    @MainActor
    public static func report() {
        // Both lite and the full SDK open the report sheet here (SNA-268: the bubble has no menu).
        openMenu()
    }

    private static func debugFeedbackConfig(_ config: Config) -> DebugFeedbackConfig {
        DebugFeedbackConfig(
            enabled: config.enabled,
            screenNameProvider: config.screenNameProvider,
            collectTimeline: config.collectTimeline,
            timelineMaxEvents: Int32(config.timelineMaxEvents),
            timelineMaxAgeSeconds: Int32(config.timelineMaxAgeSeconds),
            appVersion: config.appVersion,
            shakeToOpen: config.shakeToOpen,
            shakeSensitivity: config.shakeSensitivity,
            maxReportStorageBytes: DebugFeedbackConfig.companion.DEFAULT_MAX_REPORT_STORAGE_BYTES
        )
    }

    /// Stop and remove the debug feedback overlay.
    @MainActor
    public static func stop() {
        SnapbugDebugFeedbackIos.shared.stop()
    }

    /// Home Screen quick action type that opens the Snapbug report sheet.
    public static let openMenuShortcutType = "ai.snapbug.open_menu"

    /// Opens the Snapbug report (screenshot → report sheet) programmatically — same as tapping
    /// the overlay bubble. The name stays for source compatibility.
    @MainActor
    public static func openMenu() {
        SnapbugDebugFeedbackIos.shared.openMenu()
    }

    /// Handle a Home Screen quick action. Returns `true` if it was the Snapbug shortcut
    /// (and the menu was opened), `false` otherwise — pass other shortcuts to your own handlers.
    @MainActor
    @discardableResult
    public static func handleShortcut(_ item: UIApplicationShortcutItem) -> Bool {
        guard item.type == openMenuShortcutType else { return false }
        openMenu()
        return true
    }

    /// Mirrors the KMP SDK's `isRussianLocale` rather than introducing `.lproj`
    /// resources: the wrapper ships a single user-visible string, and an SPM
    /// package with resources changes how consumers integrate it.
    private static var isRussianLocale: Bool {
        (Locale.preferredLanguages.first ?? "en").lowercased().hasPrefix("ru")
    }

    @MainActor
    private static func registerHomeScreenShortcut() {
        let item = UIApplicationShortcutItem(
            type: openMenuShortcutType,
            localizedTitle: "Snapbug",
            localizedSubtitle: isRussianLocale ? "Сообщить о проблеме" : "Report a problem",
            icon: UIApplicationShortcutIcon(systemImageName: "ladybug"),
            userInfo: nil
        )
        var items = UIApplication.shared.shortcutItems ?? []
        // Idempotent: drop any prior Snapbug item, then append — keeps other apps'
        // shortcuts intact and avoids duplicates on repeated start().
        items.removeAll { $0.type == openMenuShortcutType }
        items.append(item)
        UIApplication.shared.shortcutItems = items
    }

    @MainActor
    private static func unregisterHomeScreenShortcut() {
        var items = UIApplication.shared.shortcutItems ?? []
        items.removeAll { $0.type == openMenuShortcutType }
        UIApplication.shared.shortcutItems = items
    }
}

// MARK: - SnapbugDebugFeedbackOverlay (Legacy)

// Legacy API — kept for backward compatibility.
// Prefer `Snapbug.start(config:)` which initializes the full SDK + overlay in one call.
@MainActor
public final class SnapbugDebugFeedbackOverlay {
    public static let shared = SnapbugDebugFeedbackOverlay()

    private init() {}

    /// Configuration for the debug feedback overlay.
    public struct Config {
        public var enabled: Bool
        public var screenNameProvider: (() -> String?)?
        public var collectTimeline: Bool
        public var timelineMaxEvents: Int
        public var timelineMaxAgeSeconds: Int
        public var appVersion: String?

        public init(
            enabled: Bool = true,
            screenNameProvider: (() -> String?)? = nil,
            collectTimeline: Bool = true,
            timelineMaxEvents: Int = 200,
            timelineMaxAgeSeconds: Int = 60,
            appVersion: String? = nil
        ) {
            self.enabled = enabled
            self.screenNameProvider = screenNameProvider
            self.collectTimeline = collectTimeline
            self.timelineMaxEvents = timelineMaxEvents
            self.timelineMaxAgeSeconds = timelineMaxAgeSeconds
            self.appVersion = appVersion
        }
    }

    /// Start the debug feedback overlay with the given configuration.
    ///
    /// This legacy `Config` predates shake-to-open, so it has no knobs for it; the
    /// overlay is started with the SDK defaults (`shakeToOpen = true`, `.medium`).
    /// Use `Snapbug.start(config:)` to control those.
    public func start(config: Config = Config()) {
        let kotlinConfig = DebugFeedbackConfig(
            enabled: config.enabled,
            screenNameProvider: config.screenNameProvider,
            collectTimeline: config.collectTimeline,
            timelineMaxEvents: Int32(config.timelineMaxEvents),
            timelineMaxAgeSeconds: Int32(config.timelineMaxAgeSeconds),
            appVersion: config.appVersion,
            shakeToOpen: true,
            shakeSensitivity: .medium,
            maxReportStorageBytes: DebugFeedbackConfig.companion.DEFAULT_MAX_REPORT_STORAGE_BYTES
        )
        SnapbugDebugFeedbackIos.shared.start(config: kotlinConfig)
    }

    /// Update the configuration at runtime.
    ///
    /// Same limitation as `start(config:)`: this legacy `Config` has no shake knobs,
    /// so the SDK defaults are re-applied on every update.
    public func updateConfig(_ config: Config) {
        let kotlinConfig = DebugFeedbackConfig(
            enabled: config.enabled,
            screenNameProvider: config.screenNameProvider,
            collectTimeline: config.collectTimeline,
            timelineMaxEvents: Int32(config.timelineMaxEvents),
            timelineMaxAgeSeconds: Int32(config.timelineMaxAgeSeconds),
            appVersion: config.appVersion,
            shakeToOpen: true,
            shakeSensitivity: .medium,
            maxReportStorageBytes: DebugFeedbackConfig.companion.DEFAULT_MAX_REPORT_STORAGE_BYTES
        )
        SnapbugDebugFeedbackIos.shared.updateConfig(config: kotlinConfig)
    }

    /// Stop and remove the debug feedback overlay.
    public func stop() {
        SnapbugDebugFeedbackIos.shared.stop()
    }
}
#else
@available(*, unavailable, message: "SnapbugSDK.xcframework is only available when building the package for iOS.")
public enum Snapbug {}

@available(*, unavailable, message: "SnapbugSDK.xcframework is only available when building the package for iOS.")
@MainActor
public final class SnapbugDebugFeedbackOverlay {
    public static let shared = SnapbugDebugFeedbackOverlay()

    private init() {}
}
#endif
