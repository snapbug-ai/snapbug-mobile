import 'dart:async';
import 'snapbug_plugin.dart';
import 'platform/snapbug_method_channel.dart';
import 'plugins/analytics/snapbug_analytics.dart';
import 'plugins/network/snapbug_network.dart';
import 'plugins/crashreporter/snapbug_crash_reporter.dart';
import 'plugins/dashboard/snapbug_dashboard.dart';
import 'plugins/logs/snapbug_logs.dart';

/// Main entry point for the Snapbug Flutter SDK.
///
/// Usage:
/// ```dart
/// // All plugins enabled by default:
/// await Snapbug.start();
///
/// // Or specify only the plugins you need:
/// await Snapbug.start(plugins: [SnapbugNetwork()]);
/// ```
class Snapbug {
  Snapbug._();

  static Snapbug? _instance;
  static final List<SnapbugFlutterPlugin> _plugins = [];
  static StreamSubscription? _eventSubscription;

  /// Returns the singleton instance, or null if not started.
  static Snapbug? get instance => _instance;

  /// Starts the Snapbug SDK with the given plugins.
  ///
  /// This is the whole integration — no Kotlin in your MainActivity and no Swift in your
  /// AppDelegate. It boots the native SDK (all native plugins plus the debug overlay) and
  /// connects the Dart plugins to the native bridge.
  ///
  /// When called without arguments, all available plugins are enabled by default.
  /// Pass an explicit list to enable only specific Dart plugins.
  ///
  /// If the host app already starts the native SDK itself, that instance is kept and only
  /// the Dart side is wired up.
  ///
  /// - [serverHost]: host of the Snapbug Desktop app. Leave `null` for a simulator or for
  ///   relay pairing; pass your Mac's LAN IP for a physical device over Wi-Fi.
  /// - [projectKey]: project key (`sb_pub_…`, from the desktop's project settings — the same
  ///   key as the release inbox). With it the phone joins its project's lobby and connects to
  ///   whichever desktop claimed it, without QR or code. Leave `null` for pairing as before.
  /// - [overlay]: Android only — `'BUBBLE'` (default), `'FAB'` or `'NONE'`.
  /// - [registerHomeScreenShortcut]: Android only. On iOS the shortcut's tap is delivered to
  ///   the app delegate, which a plugin cannot claim, so registering it here would add a
  ///   menu entry that does nothing.
  static Future<void> start({
    List<SnapbugFlutterPlugin>? plugins,
    String? serverHost,
    String? projectKey,
    bool enabled = true,
    String? appVersion,
    String overlay = 'BUBBLE',
    bool collectTimeline = true,
    int timelineMaxEvents = 200,
    int timelineMaxAgeSeconds = 60,
    bool catchFatalErrors = true,
    bool registerHomeScreenShortcut = true,
  }) async {
    _instance = Snapbug._();
    _plugins.clear();
    _plugins.addAll(plugins ?? _defaultPlugins());
    if (getPlugin<SnapbugLogs>() != null) {
      SnapbugLogs.hookDebugPrint();
    }

    // Subscribe before starting: the native side registers its bridge listeners as part of
    // start(), and a connection that lands first would otherwise go unheard.
    _eventSubscription?.cancel();
    _eventSubscription = SnapbugMethodChannel.events.listen(_onEvent);

    await SnapbugMethodChannel.startNative({
      'serverHost': serverHost,
      'projectKey': projectKey,
      'enabled': enabled,
      'appVersion': appVersion,
      'overlay': overlay,
      'collectTimeline': collectTimeline,
      'timelineMaxEvents': timelineMaxEvents,
      'timelineMaxAgeSeconds': timelineMaxAgeSeconds,
      'catchFatalErrors': catchFatalErrors,
      'registerHomeScreenShortcut': registerHomeScreenShortcut,
    });
  }

  /// Stops the SDK and cleans up resources.
  static void stop() {
    _eventSubscription?.cancel();
    _eventSubscription = null;
    _plugins.clear();
    _instance = null;
  }

  /// Sends a plugin message to the Snapbug Desktop server.
  static Future<void> sendMessage({
    required String plugin,
    required String method,
    required String body,
  }) {
    return SnapbugMethodChannel.sendMessage(
      plugin: plugin,
      method: method,
      body: body,
    );
  }

  /// Updates the server host and triggers reconnection.
  static Future<void> updateServerHost(String host) {
    return SnapbugMethodChannel.updateServerHost(host);
  }

  /// Returns the [SnapbugAnalytics] builder for the given analytics table.
  static AnalyticsBuilder analytics(String analyticsTableId) {
    return AnalyticsBuilder(analyticsTableId);
  }

  /// Returns a plugin instance by type.
  static T? getPlugin<T extends SnapbugFlutterPlugin>() {
    for (final plugin in _plugins) {
      if (plugin is T) return plugin;
    }
    return null;
  }

  /// Returns all available plugins with default configuration.
  static List<SnapbugFlutterPlugin> _defaultPlugins() {
    return [
      SnapbugNetwork(),
      SnapbugAnalytics(),
      SnapbugCrashReporter(),
      SnapbugDashboard(),
      SnapbugLogs(),
    ];
  }

  static void _onEvent(Map<String, dynamic> event) {
    final type = event['type'] as String?;

    switch (type) {
      case 'connected':
        for (final plugin in _plugins) {
          plugin.onConnected();
        }
        break;

      case 'message':
        final pluginId = event['plugin'] as String?;
        final method = event['method'] as String?;
        final body = event['body'] as String?;
        if (pluginId != null && method != null && body != null) {
          for (final plugin in _plugins) {
            if (plugin.pluginId == pluginId) {
              plugin.onMessageReceived(method, body);
            }
          }
        }
        break;
    }
  }
}
