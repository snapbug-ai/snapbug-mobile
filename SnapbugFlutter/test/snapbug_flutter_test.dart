import 'package:flutter_test/flutter_test.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

void main() {
  test('sdk entry points are available before startup', () {
    expect(Snapbug.instance, isNull);
    expect(Snapbug.analytics('events'), isA<AnalyticsBuilder>());
  });
}
