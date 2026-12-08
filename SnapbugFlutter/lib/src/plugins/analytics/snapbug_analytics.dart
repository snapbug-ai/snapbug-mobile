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

/// Mirrors [SnapbugNetwork.generateCallId]'s shape, and the native SDK's use of a
/// per-item id: the Desktop stores analytics keyed by this id with REPLACE-on-conflict,
/// so items that share an id overwrite each other instead of accumulating.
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
    // `id` and `createdAt` are stamped here, not in [AnalyticsEvent.toJson], because
    // they belong to the send — the same event object logged twice is two items.
    // Omitting them used to let the Desktop's defaults ("" / 0) apply, which collapsed
    // every event a Flutter app ever sent into a single row dated 1970.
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
