import Flutter
import UIKit
import SnapbugSDK

public class SnapbugFlutterPlugin: NSObject, FlutterPlugin {

    private var eventSink: FlutterEventSink?
    private var messageListenerRegistered = false

    public static func register(with registrar: FlutterPluginRegistrar) {
        let methodChannel = FlutterMethodChannel(
            name: "io.snapbug.sdk/snapbug",
            binaryMessenger: registrar.messenger()
        )
        let eventChannel = FlutterEventChannel(
            name: "io.snapbug.sdk/snapbug_events",
            binaryMessenger: registrar.messenger()
        )

        let instance = SnapbugFlutterPlugin()
        registrar.addMethodCallDelegate(instance, channel: methodChannel)
        eventChannel.setStreamHandler(instance)
    }

    // MARK: - MethodCallHandler

    public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
        switch call.method {
        case "start":
            let args = call.arguments as? [String: Any] ?? [:]
            result(startNativeSdk(args))

        case "sendMessage":
            guard let args = call.arguments as? [String: Any],
                  let plugin = args["plugin"] as? String,
                  let method = args["method"] as? String,
                  let body = args["body"] as? String else {
                result(FlutterError(code: "INVALID_ARGS", message: "plugin, method, and body are required", details: nil))
                return
            }
            snapbugInstance?.sendPluginMessage(plugin: plugin, method: method, body: body)
            result(nil)

        case "updateServerHost":
            guard let args = call.arguments as? [String: Any],
                  let host = args["host"] as? String else {
                result(FlutterError(code: "INVALID_ARGS", message: "host is required", details: nil))
                return
            }
            snapbugInstance?.updateServerHost(host: host)
            result(nil)

        case "getServerAddress":
            result(snapbugInstance?.serverAddress)

        case "isInitialized":
            result(snapbugInstance != nil)

        default:
            result(FlutterMethodNotImplemented)
        }
    }

    // MARK: - Native SDK start

    /// Boots the native SDK with every plugin installed, so a Flutter app needs no Swift of
    /// its own: `Snapbug.start()` in Dart is the whole integration.
    ///
    /// Previously the plugin only bridged an SDK someone else had already started, and every
    /// host app had to paste ~35 lines of `startSnapbug(...)` into its AppDelegate. That is
    /// not an integration a Flutter developer should have to write — and getting it wrong
    /// left the plugin silently inert, since every method here no-ops on a nil instance.
    ///
    /// Returns `false` when the SDK was already running (a host that still calls
    /// `startSnapbug` itself keeps working, and a repeated `Snapbug.start()` is harmless).
    private func startNativeSdk(_ args: [String: Any]) -> Bool {
        guard snapbugInstance == nil else { return false }

        let serverHost = args["serverHost"] as? String
        let projectKey = args["projectKey"] as? String
        let enabled = args["enabled"] as? Bool ?? true
        let catchFatalErrors = args["catchFatalErrors"] as? Bool ?? true
        let collectTimeline = args["collectTimeline"] as? Bool ?? true
        let timelineMaxEvents = args["timelineMaxEvents"] as? Int ?? 200
        let timelineMaxAgeSeconds = args["timelineMaxAgeSeconds"] as? Int ?? 60
        let appVersion = args["appVersion"] as? String
            ?? Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String
        // registerHomeScreenShortcut is deliberately not read here. Registering the icon is
        // only half of it — the tap arrives at the app delegate's performActionForShortcutItem,
        // which a plugin cannot claim without the host wiring it up. Registering alone would
        // add a menu entry that does nothing. Android-only, and documented as such.

        SnapbugConfigurationKt.startSnapbug(
            context: SnapbugContext(),
            block: { config in
                if let host = serverHost {
                    config.serverHost = host
                }
                config.projectKey = projectKey
                config.install(factory: SnapbugDebugFeedback.shared, configure: { _ in })
                config.install(factory: SnapbugAnalytics.shared, configure: { _ in })
                config.install(factory: SnapbugCrashReporter.shared, configure: { c in
                    (c as? SnapbugCrashReporterConfig)?.catchFatalErrors = catchFatalErrors
                })
                config.install(factory: SnapbugDevice.shared, configure: { _ in })
                config.install(factory: SnapbugNetwork.shared, configure: { _ in })
                config.install(factory: SnapbugLogs.shared, configure: { _ in })
                config.install(factory: SnapbugPerformance.shared, configure: { _ in })
                config.install(factory: SnapbugFiles.shared, configure: { _ in })
                config.install(factory: SnapbugPreferences.shared, configure: { _ in })
                config.install(factory: SnapbugDashboard.shared, configure: { _ in })
            }
        )

        // shakeToOpen / shakeSensitivity are deliberately not read from args — flag
        // plumbing to Flutter is out of scope for shake-to-open. SDK defaults apply.
        let overlayConfig = DebugFeedbackConfig(
            enabled: enabled,
            screenNameProvider: nil,
            collectTimeline: collectTimeline,
            timelineMaxEvents: Int32(timelineMaxEvents),
            timelineMaxAgeSeconds: Int32(timelineMaxAgeSeconds),
            appVersion: appVersion,
            shakeToOpen: true,
            shakeSensitivity: .medium,
            maxReportStorageBytes: DebugFeedbackConfig.companion.DEFAULT_MAX_REPORT_STORAGE_BYTES
        )
        DispatchQueue.main.async {
            SnapbugDebugFeedbackIos.shared.start(config: overlayConfig)
        }

        // The event channel is usually listening before the SDK exists, so onListen found no
        // instance to attach to. Now that there is one, attach.
        registerBridgeListeners()
        return true
    }

    // MARK: - Bridge Listeners

    private func registerBridgeListeners() {
        guard !messageListenerRegistered else { return }
        guard let snapbug = snapbugInstance else { return }

        snapbug.addBridgeMessageListener(listener: SnapbugBridgeMessageListenerImpl { [weak self] plugin, method, body in
            DispatchQueue.main.async {
                self?.eventSink?([
                    "type": "message",
                    "plugin": plugin,
                    "method": method,
                    "body": body,
                ])
            }
        })

        snapbug.addBridgeConnectionListener(listener: SnapbugBridgeConnectionListenerImpl { [weak self] in
            DispatchQueue.main.async {
                self?.eventSink?(["type": "connected"])
            }
        })

        messageListenerRegistered = true
    }

    // MARK: - Helpers

    private var snapbugInstance: Snapbug? {
        return Snapbug.companion.instance
    }
}

// MARK: - FlutterStreamHandler

extension SnapbugFlutterPlugin: FlutterStreamHandler {
    public func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
        self.eventSink = events
        registerBridgeListeners()
        return nil
    }

    public func onCancel(withArguments arguments: Any?) -> FlutterError? {
        self.eventSink = nil
        return nil
    }
}

// MARK: - Bridge Listener Wrappers

/// Wraps a Swift closure into a KMP-compatible SnapbugBridgeMessageListener.
private class SnapbugBridgeMessageListenerImpl: NSObject, SnapbugBridgeMessageListener {
    private let handler: (String, String, String) -> Void

    init(handler: @escaping (String, String, String) -> Void) {
        self.handler = handler
    }

    func onMessageReceived(plugin: String, method: String, body: String) {
        handler(plugin, method, body)
    }
}

/// Wraps a Swift closure into a KMP-compatible SnapbugBridgeConnectionListener.
private class SnapbugBridgeConnectionListenerImpl: NSObject, SnapbugBridgeConnectionListener {
    private let handler: () -> Void

    init(handler: @escaping () -> Void) {
        self.handler = handler
    }

    func onConnected() {
        handler()
    }
}
