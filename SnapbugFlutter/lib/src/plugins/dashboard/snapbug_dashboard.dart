import 'dart:convert';

import '../../snapbug.dart';
import '../../snapbug_plugin.dart';
import '../../protocol.dart';

/// Snapbug dashboard plugin for Flutter.
///
/// Pushes custom sections (text, plain text, JSON, markdown) to the
/// Snapbug Desktop Dashboard tab. Interactive elements (buttons, forms)
/// are not supported from Dart yet — they need callback routing.
///
/// ```dart
/// Snapbug.getPlugin<SnapbugDashboard>()!
///     .section('flutter-demo', 'Demo feed')
///     .text('ticks', '42')
///     .json('state', '{"running": true}')
///     .push();
/// ```
class SnapbugDashboard extends SnapbugFlutterPlugin {
  @override
  String get pluginId => Protocol.dashboardPlugin;

  /// Last pushed body per dashboard id — re-sent on reconnect, mirroring the
  /// native plugin's cache.
  final Map<String, String> _lastBodies = {};

  /// Starts a section builder for the dashboard [dashboardId].
  /// Calling [DashboardSectionBuilder.push] replaces that dashboard's content.
  DashboardSectionBuilder section(String dashboardId, String name) {
    return DashboardSectionBuilder._(this, dashboardId, name);
  }

  @override
  void onConnected() {
    for (final body in _lastBodies.values) {
      _send(body);
    }
  }

  void _push(String dashboardId, String body) {
    _lastBodies[dashboardId] = body;
    _send(body);
  }

  void _send(String body) {
    Snapbug.sendMessage(
      plugin: Protocol.dashboardPlugin,
      method: Protocol.dashboardUpdate,
      body: body,
    );
  }
}

/// Builder for a single dashboard section. Element JSON shapes mirror the
/// KMP SDK's JsonMapper.kt so the desktop DashboardMessageParser accepts them.
class DashboardSectionBuilder {
  DashboardSectionBuilder._(this._plugin, this.dashboardId, this.name);

  final SnapbugDashboard _plugin;
  final String dashboardId;
  final String name;
  final List<Map<String, Object?>> _elements = [];

  DashboardSectionBuilder text(String label, String value) {
    _elements.add({
      'text': {'label': label, 'value': value},
    });
    return this;
  }

  DashboardSectionBuilder label(String label) {
    _elements.add({
      'label': {'label': label},
    });
    return this;
  }

  DashboardSectionBuilder plainText(String label, String value) {
    _elements.add({
      'plainText': {'label': label, 'value': value, 'type': 'text'},
    });
    return this;
  }

  DashboardSectionBuilder json(String label, String value) {
    _elements.add({
      'plainText': {'label': label, 'value': value, 'type': 'json'},
    });
    return this;
  }

  DashboardSectionBuilder markdown(String label, String value) {
    _elements.add({
      'markdown': {'label': label, 'value': value},
    });
    return this;
  }

  /// Serializes the section and pushes it, replacing the dashboard's content.
  void push() {
    _plugin._push(dashboardId, buildBody());
  }

  /// The `Dashboard/update` message body (exposed for tests).
  String buildBody() {
    return jsonEncode({
      'dashboardId': dashboardId,
      'containers': [
        {
          'name': name,
          'elements': _elements,
          'containerConfig': {'containerType': 'SECTION'},
        },
      ],
    });
  }
}
