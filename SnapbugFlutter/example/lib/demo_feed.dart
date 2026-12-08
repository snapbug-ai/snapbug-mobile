import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

/// Background demo-data generator: keeps the inspector tabs alive without
/// manual clicking. Round-robins over logs, analytics, network (+images),
/// prefs, file writes and a live dashboard section with a 3-10s jitter.
class DemoFeed {
  DemoFeed._();

  static final DemoFeed instance = DemoFeed._();

  static const prefsKey = 'demo_mode';

  final _random = Random();
  final _dio = Dio()
    ..interceptors.add(
      SnapbugDioInterceptor(isImage: (url) => url.contains('picsum')),
    );

  Timer? _timer;
  int _ticks = 0;

  bool get isRunning => _timer != null;

  void start() {
    if (_timer != null) return;
    _pushDashboard('started');
    _scheduleNext();
  }

  void stop() {
    _timer?.cancel();
    _timer = null;
    _pushDashboard('stopped');
  }

  void _scheduleNext() {
    _timer = Timer(Duration(milliseconds: 3000 + _random.nextInt(7000)), () async {
      final action = await _runAction();
      _ticks++;
      _pushDashboard(action);
      if (_timer != null) _scheduleNext();
    });
  }

  Future<String> _runAction() async {
    try {
      switch (_ticks % 8) {
        case 0:
          _log();
          return 'log line';
        case 1:
          _analytics();
          return 'analytics event';
        case 2:
          await _dio.get('https://jsonplaceholder.typicode.com/todos/${1 + _random.nextInt(50)}');
          return 'HTTP GET';
        case 3:
          await _dio.get(
            'https://picsum.photos/id/${1 + _random.nextInt(100)}/300/200',
            options: Options(responseType: ResponseType.bytes),
          );
          return 'image fetch';
        case 4:
          await _dio.post(
            'https://jsonplaceholder.typicode.com/posts',
            data: {'event': 'demo-feed', 'tick': _ticks},
          );
          return 'HTTP POST';
        case 5:
          final prefs = await SharedPreferences.getInstance();
          await prefs.setInt('demo_tick', _ticks);
          await prefs.setString('demo_last_action', 'prefs write');
          return 'prefs write';
        case 6:
          await _writeDemoFile();
          return 'file write';
        default:
          _log();
          return 'log line';
      }
    } catch (e) {
      debugPrint('DemoFeed action failed: $e');
      return 'failed';
    }
  }

  void _log() {
    final pool = [
      () => debugPrint('DemoFeed verbose: cache warmed, ${10 + _random.nextInt(190)} entries'),
      () => debugPrint('DemoFeed debug: refresh scheduled in ${1 + _random.nextInt(29)}s'),
      () => print('DemoFeed info: user session active for ${1 + _random.nextInt(119)} min'),
      () => print('DemoFeed warn: response took ${300 + _random.nextInt(2200)}ms, above budget'),
      () => print('DemoFeed error: retry ${1 + _random.nextInt(3)}/3 for sync job'),
    ];
    pool[_random.nextInt(pool.length)]();
  }

  void _analytics() {
    final pool = <(String, Map<String, String>)>[
      ('screen_view', {'screen': 'ProductList'}),
      ('product_impression', {'product_id': '${1 + _random.nextInt(8)}'}),
      ('add_to_cart', {'product_id': '${1 + _random.nextInt(8)}', 'price': '\$${10 + _random.nextInt(190)}.99'}),
      ('search', {'query': ['shoes', 'headphones', 'coffee', 'lamp'][_random.nextInt(4)]}),
      ('checkout_step', {'step': '${1 + _random.nextInt(3)}'}),
    ];
    final (event, props) = pool[_random.nextInt(pool.length)];
    Snapbug.analytics('firebase').logEvents([AnalyticsEvent(event, properties: props)]);
  }

  Future<void> _writeDemoFile() async {
    final documents = await getApplicationDocumentsDirectory();
    final dir = Directory('${documents.path}/demo');
    await dir.create(recursive: true);
    final file = File('${dir.path}/demo-log-${_ticks % 5}.json');
    await file.writeAsString(jsonEncode({
      'tick': _ticks,
      'writtenAtMs': DateTime.now().millisecondsSinceEpoch,
      'message': 'rotating demo payload for the Files tab',
    }));
  }

  void _pushDashboard(String lastAction) {
    Snapbug.getPlugin<SnapbugDashboard>()
        ?.section('flutter-demo', 'Demo feed')
        .text('running', '$isRunning')
        .text('ticks', '$_ticks')
        .text('last action', lastAction)
        .push();
  }
}
