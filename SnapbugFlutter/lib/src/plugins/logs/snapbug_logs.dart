import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../../protocol.dart';
import '../../snapbug.dart';
import '../../snapbug_plugin.dart';

/// Streams Dart-side log lines to the Snapbug inspector as `logs/logEntry`.
///
/// Needed on **iOS only**: the Flutter engine routes Dart `print`/`debugPrint`
/// to os_log (unified logging), which the native stdout/stderr capture cannot
/// see. On Android everything already lands in logcat and is captured by the
/// native `SnapbugLogs` plugin — forwarding there again would duplicate lines.
///
/// [debugPrint] (and therefore Flutter framework error dumps, which go through
/// it) is hooked automatically by `Snapbug.start()`. Plain `print()` can only
/// be intercepted through a zone — wrap your `runApp` with
/// [SnapbugLogs.zoneSpecification]:
///
/// ```dart
/// runZonedGuarded(() async {
///   await Snapbug.start();
///   runApp(const MyApp());
/// }, (error, stack) {
///   SnapbugCrashReporter.reportError(error, stack);
/// }, zoneSpecification: SnapbugLogs.zoneSpecification());
/// ```
class SnapbugLogs extends SnapbugFlutterPlugin {
  @override
  String get pluginId => Protocol.logsPlugin;

  static bool _debugPrintHooked = false;
  static bool _zoneHooked = false;

  /// Whether Dart-side forwarding is required on this platform.
  static bool get _shouldForward => !kIsWeb && Platform.isIOS;

  /// Wraps the global [debugPrint] so every line is forwarded. Idempotent.
  /// Called automatically by `Snapbug.start()`.
  ///
  /// When [zoneSpecification] is also installed, the wrapper stays passive:
  /// the default `debugPrint` prints through `print`, so the zone handler
  /// already forwards the line — forwarding here again would duplicate it.
  static void hookDebugPrint() {
    if (_debugPrintHooked || !_shouldForward) return;
    _debugPrintHooked = true;
    final original = debugPrint;
    debugPrint = (String? message, {int? wrapWidth}) {
      if (message != null && !_zoneHooked) forward(message);
      original(message, wrapWidth: wrapWidth);
    };
  }

  /// A [ZoneSpecification] that forwards plain `print()` calls.
  /// Pass to `runZonedGuarded(..., zoneSpecification: ...)`.
  static ZoneSpecification zoneSpecification() {
    _zoneHooked = true;
    return ZoneSpecification(
      print: (self, parent, zone, line) {
        if (_shouldForward) forward(line);
        parent.print(zone, line);
      },
    );
  }

  /// Sends one log line to the inspector (queued while offline).
  static void forward(String message, {String level = 'I'}) {
    Snapbug.sendMessage(
      plugin: Protocol.logsPlugin,
      method: Protocol.logsLogEntry,
      body: jsonEncode({
        'level': level,
        'tag': 'flutter',
        'message': message,
        'timestamp': DateTime.now().millisecondsSinceEpoch,
        'pid': pid,
      }),
    );
  }
}
