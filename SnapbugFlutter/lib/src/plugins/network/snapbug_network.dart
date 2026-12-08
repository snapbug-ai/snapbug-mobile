import 'dart:convert';

import '../../snapbug.dart';
import '../../snapbug_plugin.dart';
import '../../protocol.dart';

/// Snapbug network plugin for Flutter.
///
/// Provides methods to log HTTP requests and responses to the Snapbug Desktop.
/// Use [SnapbugDioInterceptor] for automatic Dio integration,
/// or call [logRequest] / [logResponse] manually.
class SnapbugNetwork extends SnapbugFlutterPlugin {
  @override
  String get pluginId => Protocol.networkPlugin;

  int _callCounter = 0;

  /// Generates a unique call ID for correlating requests with responses.
  String generateCallId() {
    _callCounter++;
    return 'flutter_${DateTime.now().millisecondsSinceEpoch}_$_callCounter';
  }

  /// Logs an HTTP request to the Snapbug Desktop.
  void logRequest({
    required String callId,
    required String url,
    required String method,
    Map<String, String> headers = const {},
    String? body,
    int? size,
  }) {
    final json = jsonEncode({
      'snapbugCallId': callId,
      'snapbugNetworkType': 'HTTP',
      'isMocked': false,
      'url': url,
      'method': method,
      'startTime': DateTime.now().millisecondsSinceEpoch,
      'requestBody': body,
      'requestHeaders': headers,
      if (size != null) 'requestSize': size,
    });

    Snapbug.sendMessage(
      plugin: Protocol.networkPlugin,
      method: Protocol.logNetworkCallRequest,
      body: json,
    );
  }

  /// Logs an HTTP response to the Snapbug Desktop.
  void logResponse({
    required String callId,
    required double durationMs,
    int? statusCode,
    String? contentType,
    String? body,
    int? size,
    Map<String, String> headers = const {},
    String? error,
    bool isImage = false,
    String? imageBase64,
  }) {
    final json = jsonEncode({
      'snapbugCallId': callId,
      'durationMs': durationMs,
      'snapbugNetworkType': 'HTTP',
      'isMocked': false,
      'responseHttpCode': statusCode,
      'responseContentType': contentType,
      'responseBody': body,
      if (size != null) 'responseSize': size,
      'responseHeaders': headers,
      if (error != null) 'responseError': error,
      'isImage': isImage,
      if (imageBase64 != null) 'imageBase64': imageBase64,
    });

    Snapbug.sendMessage(
      plugin: Protocol.networkPlugin,
      method: Protocol.logNetworkCallResponse,
      body: json,
    );
  }
}
