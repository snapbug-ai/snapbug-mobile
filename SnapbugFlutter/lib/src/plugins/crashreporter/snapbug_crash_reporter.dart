import 'dart:convert';
import 'dart:isolate';

import 'package:flutter/foundation.dart';

import '../../snapbug.dart';
import '../../snapbug_plugin.dart';
import '../../protocol.dart';

/// Snapbug crash reporter plugin for Flutter.
///
/// Automatically captures Flutter framework errors and uncaught Dart exceptions,
/// then sends them to the Snapbug Desktop for inspection.
///
/// Usage:
/// ```dart
/// void main() {
///   runZonedGuarded(() async {
///     WidgetsFlutterBinding.ensureInitialized();
///     await Snapbug.start(plugins: [
///       SnapbugCrashReporter(catchFatalErrors: true),
///     ]);
///     runApp(MyApp());
///   }, (error, stack) {
///     SnapbugCrashReporter.reportError(error, stack);
///   });
/// }
/// ```
class SnapbugCrashReporter extends SnapbugFlutterPlugin {
  /// Whether to set up global error handlers automatically.
  final bool catchFatalErrors;

  FlutterExceptionHandler? _previousFlutterErrorHandler;

  SnapbugCrashReporter({this.catchFatalErrors = false});

  @override
  String get pluginId => Protocol.crashReporterPlugin;

  @override
  void onConnected() {
    if (catchFatalErrors) {
      _setupErrorHandlers();
    }
  }

  void _setupErrorHandlers() {
    // Capture Flutter framework errors
    _previousFlutterErrorHandler = FlutterError.onError;
    FlutterError.onError = (details) {
      reportError(
        details.exception,
        details.stack ?? StackTrace.current,
      );
      _previousFlutterErrorHandler?.call(details);
    };

    // Capture uncaught platform errors
    PlatformDispatcher.instance.onError = (error, stack) {
      reportError(error, stack);
      return false; // Let the framework handle it too
    };

    // Capture isolate errors
    Isolate.current.addErrorListener(RawReceivePort((pair) {
      final errorAndStack = pair as List<dynamic>;
      reportError(
        errorAndStack[0],
        StackTrace.fromString(errorAndStack[1]?.toString() ?? ''),
      );
    }).sendPort);
  }

  /// Reports an error to the Snapbug Desktop.
  ///
  /// Can be called manually or is called automatically when
  /// [catchFatalErrors] is enabled.
  static void reportError(dynamic error, StackTrace stackTrace) {
    final json = jsonEncode({
      'message': error.toString(),
      'stackTrace': stackTrace.toString(),
      'timestamp': DateTime.now().millisecondsSinceEpoch,
      'isFatal': true,
    });

    Snapbug.sendMessage(
      plugin: Protocol.crashReporterPlugin,
      method: Protocol.reportCrash,
      body: json,
    );
  }
}
