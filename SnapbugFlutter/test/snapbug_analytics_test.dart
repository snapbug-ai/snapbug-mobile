import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

/// The Desktop stores analytics keyed by `id` and inserts with REPLACE, so items sharing
/// an id overwrite each other. Sending events without an id used to leave a Flutter app
/// with exactly one analytics row, dated 1970 — these tests pin the fields that prevent it.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('io.snapbug.sdk/snapbug');
  late List<Map<String, dynamic>> sent;

  /// Decodes every analytics item handed to the native bridge.
  List<Map<String, dynamic>> items() => sent
      .where((call) => call['plugin'] == 'Analytics')
      .expand((call) => (jsonDecode(call['body'] as String) as List).cast<Map<String, dynamic>>())
      .toList();

  setUp(() {
    sent = [];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'sendMessage') {
        sent.add(Map<String, dynamic>.from(call.arguments as Map));
      }
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('каждое событие несёт непустой id', () async {
    Snapbug.analytics('firebase').logEvents([const AnalyticsEvent('purchase')]);
    await Future<void>.delayed(Duration.zero);

    expect(items(), hasLength(1));
    expect(items().single['id'], isA<String>());
    expect(items().single['id'] as String, isNotEmpty);
  });

  test('два события получают РАЗНЫЕ id — иначе второе затрёт первое', () async {
    Snapbug.analytics('firebase').logEvents([
      const AnalyticsEvent('a'),
      const AnalyticsEvent('b'),
    ]);
    await Future<void>.delayed(Duration.zero);

    final decoded = items();
    expect(decoded, hasLength(2));
    expect(decoded[0]['id'], isNot(equals(decoded[1]['id'])));
  });

  test('повторная отправка того же объекта события даёт разные id', () async {
    const event = AnalyticsEvent('repeated');
    final builder = Snapbug.analytics('firebase');
    builder.logEvents([event]);
    builder.logEvents([event]);
    await Future<void>.delayed(Duration.zero);

    final decoded = items();
    expect(decoded, hasLength(2));
    expect(decoded[0]['id'], isNot(equals(decoded[1]['id'])));
  });

  test('createdAt — реальное время, а не 0', () async {
    final before = DateTime.now().millisecondsSinceEpoch;
    Snapbug.analytics('firebase').logEvents([const AnalyticsEvent('purchase')]);
    await Future<void>.delayed(Duration.zero);
    final after = DateTime.now().millisecondsSinceEpoch;

    final createdAt = items().single['createdAt'] as int;
    expect(createdAt, greaterThanOrEqualTo(before));
    expect(createdAt, lessThanOrEqualTo(after));
  });

  test('таблица, имя события и свойства доезжают', () async {
    Snapbug.analytics('mixpanel').logEvents([
      const AnalyticsEvent('purchase', properties: {'amount': '9.99'}),
    ]);
    await Future<void>.delayed(Duration.zero);

    final item = items().single;
    expect(item['analyticsTableId'], 'mixpanel');
    expect(item['eventName'], 'purchase');
    expect(item['properties'], [
      {'name': 'amount', 'value': '9.99'},
    ]);
  });
}
