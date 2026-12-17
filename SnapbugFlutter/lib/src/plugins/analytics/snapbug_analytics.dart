import 'dart:convert';

import '../../snapbug.dart';
import '../../snapbug_plugin.dart';
import '../../protocol.dart';

/// Snapbug analytics plugin for Flutter.
///
/// Logs analytics events to the Snapbug Desktop for inspection.
///
/// Usage:
/// ```dart
/// Snapbug.analytics('firebase').logEvents([
///   AnalyticsEvent('purchase', properties: {'amount': '9.99'}),
/// ]);
/// ```
class SnapbugAnalytics extends SnapbugFlutterPlugin {
  @override
  String get pluginId => Protocol.analyticsPlugin;
}

/// Analytics event to log.
class AnalyticsEvent {
  final String eventName;
  final Map<String, String> properties;

  const AnalyticsEvent(this.eventName, {this.properties = const {}});

  Map<String, dynamic> toJson() => {
        'eventName': eventName,
        'properties': properties.entries
            .map((e) => {'name': e.key, 'value': e.value})
            .toList(),
      };
}

int _analyticsCounter = 0;

/// The desktop stores analytics keyed by this id with replace-on-conflict, so every
/// item needs a unique one or items overwrite each other.
String _newAnalyticsId() {
  _analyticsCounter++;
  return 'flutter_${DateTime.now().millisecondsSinceEpoch}_$_analyticsCounter';
}

/// Builder for sending analytics events to a specific analytics table.
class AnalyticsBuilder {
  final String analyticsTableId;

  const AnalyticsBuilder(this.analyticsTableId);

  /// Logs analytics events to the Snapbug Desktop.
  void logEvents(List<AnalyticsEvent> events) {
    // `id` and `createdAt` belong to the send, not the event: the same event object
    // logged twice is two items. Without them the desktop's defaults ("" / 0) would
    // collapse every event into one row dated 1970.
    final items = events
        .map((e) => {
              'id': _newAnalyticsId(),
              'analyticsTableId': analyticsTableId,
              'createdAt': DateTime.now().millisecondsSinceEpoch,
              ...e.toJson(),
            })
        .toList();

    final json = jsonEncode(items);

    Snapbug.sendMessage(
      plugin: Protocol.analyticsPlugin,
      method: Protocol.analyticsAddItems,
      body: json,
    );
  }
}
