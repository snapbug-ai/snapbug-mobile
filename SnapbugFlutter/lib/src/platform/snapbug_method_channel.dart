import 'dart:async';
import 'package:flutter/services.dart';

/// Low-level bridge to the native Snapbug SDK via platform channels.
class SnapbugMethodChannel {
  static const _methodChannel = MethodChannel('io.snapbug.sdk/snapbug');
  static const _eventChannel = EventChannel('io.snapbug.sdk/snapbug_events');

  static Stream<Map<String, dynamic>>? _eventStream;

  /// Boots the native SDK (all plugins + debug overlay).
  ///
  /// Returns `true` when this call started it, `false` when it was already running —
  /// either because the host app starts it itself or because [start] ran twice.
  static Future<bool> startNative(Map<String, dynamic> options) async {
    return await _methodChannel.invokeMethod<bool>('start', options) ?? false;
  }

  /// Sends a plugin message to the Snapbug Desktop server.
  static Future<void> sendMessage({
    required String plugin,
    required String method,
    required String body,
  }) async {
    await _methodChannel.invokeMethod('sendMessage', {
      'plugin': plugin,
      'method': method,
      'body': body,
    });
  }

  /// Updates the server host and triggers reconnection.
  static Future<void> updateServerHost(String host) async {
    await _methodChannel.invokeMethod('updateServerHost', {'host': host});
  }

  /// Returns the current server address.
  static Future<String?> getServerAddress() async {
    return await _methodChannel.invokeMethod<String>('getServerAddress');
  }

  /// Checks whether the native Snapbug SDK is initialized.
  static Future<bool> isInitialized() async {
    return await _methodChannel.invokeMethod<bool>('isInitialized') ?? false;
  }

  /// Stream of events from the native SDK (messages and connection state).
  static Stream<Map<String, dynamic>> get events {
    _eventStream ??= _eventChannel
        .receiveBroadcastStream()
        .map((event) => Map<String, dynamic>.from(event as Map));
    return _eventStream!;
  }
}
