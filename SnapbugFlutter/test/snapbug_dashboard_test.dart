import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

void main() {
  test('dashboard section body matches the KMP JsonMapper wire format', () {
    final body = SnapbugDashboard()
        .section('flutter-demo', 'Demo feed')
        .text('ticks', '42')
        .label('Status')
        .plainText('note', 'hello')
        .json('state', '{"running":true}')
        .markdown('release', '# Note')
        .buildBody();

    final decoded = jsonDecode(body) as Map<String, dynamic>;
    expect(decoded['dashboardId'], 'flutter-demo');

    final containers = decoded['containers'] as List<dynamic>;
    expect(containers, hasLength(1));

    final container = containers.single as Map<String, dynamic>;
    expect(container['name'], 'Demo feed');
    expect(container['containerConfig'], {'containerType': 'SECTION'});

    final elements = container['elements'] as List<dynamic>;
    expect(elements, [
      {
        'text': {'label': 'ticks', 'value': '42'},
      },
      {
        'label': {'label': 'Status'},
      },
      {
        'plainText': {'label': 'note', 'value': 'hello', 'type': 'text'},
      },
      {
        'plainText': {'label': 'state', 'value': '{"running":true}', 'type': 'json'},
      },
      {
        'markdown': {'label': 'release', 'value': '# Note'},
      },
    ]);
  });

  test('dashboard plugin id matches the wire plugin name', () {
    expect(SnapbugDashboard().pluginId, 'Dashboard');
  });
}
