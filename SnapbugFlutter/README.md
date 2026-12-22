# snapbug_flutter

[![pub package](https://img.shields.io/pub/v/snapbug_flutter.svg)](https://pub.dev/packages/snapbug_flutter)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Dart](https://img.shields.io/badge/Dart-%3E%3D3.5.4-02569B.svg)](https://dart.dev)

Snapbug SDK для Flutter позволяет инспектировать network-запросы, analytics events, crashes и другие данные в реальном времени в приложении Snapbug на компьютере (или в Chrome-расширении Snapbug).

## Возможности

- **Network Inspection** — `Dio` interceptor автоматически логирует HTTP-запросы и ответы
- **Analytics** — пересылка analytics events из Firebase, Mixpanel или собственного provider-а
- **Crash Reporter** — автоматический захват Flutter framework errors, Dart exceptions и isolate errors
- **Logs** — Dart-логи (`print`/`debugPrint`, стектрейсы framework-ошибок) в реальном времени в инспекторе
- **Dashboard** — собственные секции (текст, JSON, markdown) во вкладке Dashboard

## Установка

> Пользуетесь ИИ-агентом для кода? `npx skills add snapbug-ai/skills`, затем попросите его добавить Snapbug — или дайте ему ссылку https://snapbug.ai/llms-full.txt.

```bash
flutter pub add snapbug_flutter
```

Или вручную в `pubspec.yaml`:

```yaml
dependencies:
  snapbug_flutter: ^1.0.11
```

Нативный SDK подтягивается сам: Android — `ai.snapbug:snapbug` с Maven Central,
iOS — под `Snapbug` с CocoaPods trunk (обычный `pod install`). Trunk CocoaPods с 02.12.2026 только для чтения, поэтому поды `Snapbug` заморожены на 1.0.8 — на iOS обёртка работает с нативным SDK 1.0.8, пока не переедет на SPM. `ai.snapbug:*` в Gradle
добавлять не нужно (исключение — [собственный нативный старт](#если-стартуете-sdk-сами)).

`flutter pub get` заодно создаёт `ios/Podfile`, если его ещё не было, — запускайте его до правок
Podfile (см. [Release-сборка iOS](#release-сборка-ios)).

### Android

В `android/app/build.gradle(.kts)` `minSdk` должен быть не ниже 23. Старые версии Flutter по
умолчанию дают 21, поэтому `minSdk = flutter.minSdkVersion` замените на
`minSdk = Math.max(23, flutter.minSdkVersion)` (Groovy) или
`minSdk = maxOf(23, flutter.minSdkVersion)` (Kotlin DSL).

Минимальный тулчейн Android-части (шаблоны старых версий, например Flutter 3.24, ниже него):

| Что | Минимум | Где |
|---|---|---|
| `compileSdk` | 36 | `android/app/build.gradle(.kts)` |
| Android Gradle plugin | 8.6.0 | `android/settings.gradle(.kts)` или `android/build.gradle` |
| Gradle wrapper | 8.7 | `android/gradle/wrapper/gradle-wrapper.properties` |
| Kotlin Gradle plugin | 2.2 | `org.jetbrains.kotlin.android` рядом с AGP |

## Быстрый старт

```dart
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

void main() {
  runZonedGuarded(() async {
    WidgetsFlutterBinding.ensureInitialized();

    // Одна строка — все плагины включены по умолчанию
    await Snapbug.start();

    runApp(const MyApp());
  }, (error, stack) {
    SnapbugCrashReporter.reportError(error, stack);
  });
}
```

Это вся интеграция: `Snapbug.start()` поднимает и нативный SDK через плагин — ни Kotlin в
`MainActivity`, ни Swift в `AppDelegate` писать не нужно. Настройки — параметрами:

```dart
await Snapbug.start(
  serverHost: '192.168.1.42',   // LAN-IP мака для физического устройства; для симулятора и relay — не нужен
  projectKey: 'sb_pub_…',       // ключ проекта: телефон сам подключается через лобби, без QR/кода
  overlay: 'BUBBLE',            // только Android: BUBBLE (по умолчанию; с SDK 1.0.9 пузыря нет — шейк → шторка отчёта, пузырь только во время записи), FAB или NONE
  appVersion: '1.0.0',
);
```

С SDK 1.0.9 (ещё не вышел) цвета шторки отчёта можно задать без кода: Android — `<meta-data>`
`ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`) и `ai.snapbug.ACCENT` (`#RRGGBB`), iOS —
Info.plist `SnapbugSheetTheme` / `SnapbugAccent`. Обёртка пока собирается на опубликованном 1.0.8.

### Если стартуете SDK сами

Нужно, только когда требуется нативная настройка без Dart-эквивалента — например объявить
собственные деплинки приложения. Тогда `Snapbug.start()` увидит уже поднятый SDK и лишь
подключит Dart-плагины к мосту. Для такого вызова добавьте в `android/app/build.gradle`
ровно эту пару строк:

```kotlin
dependencies {
    debugImplementation("ai.snapbug:snapbug:1.0.20")
    releaseImplementation("ai.snapbug:snapbug-no-op:1.0.20")
}
```

Оба артефакта через `api` отдают все плагины. Отдельные артефакты плагинов
(`snapbug-core`, `snapbug-okhttp-interceptor`, `snapbug-transport-webrtc-no-op`, …) добавлять не
нужно — в release они дадут `Duplicate class`.

```kotlin
class MainActivity : FlutterActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Snapbug.start(this) {
            overlay = OverlayMode.BUBBLE
            deeplinks { deeplink("myapp://product", label = "Open product") }
        }
    }
}
```

## Release-сборка iOS

На Android релизный двойник подключается сам через `releaseImplementation`. У CocoaPods
такого механизма нет, поэтому добавьте в `ios/Podfile` приложения две строки. Вверху Podfile
задайте (или раскомментируйте) `platform :ios, '15.0'`; если `IPHONEOS_DEPLOYMENT_TARGET` таргета
Runner и `MinimumOSVersion` в `ios/Flutter/AppFrameworkInfo.plist` ниже 15.0 — поднимите их.

```ruby
# внутри target 'Runner'
pod 'Snapbug',       '~> 1.0.8', :configurations => ['Debug']
pod 'Snapbug-no-op', '~> 1.0.8', :configurations => ['Release', 'Profile']
```

`Profile` у Flutter собирается как release, поэтому по умолчанию он в списке no-op. В живой
список его стоит переносить, только если тестировщики получают profile-сборки. Затем
`cd ios && pod install`.

`Snapbug-no-op` — тот же `import Snapbug` с теми же классами, только каждый вызов пустой.
Плагин компилируется против него без правок, а App Store-сборка не тянет ни инспектор,
ни оверлей: `Snapbug.framework` в бандле — 6.7 МБ вместо 31 МБ. Debug при этом продолжает
собираться с живым SDK.

## Network Plugin

Добавьте `SnapbugDioInterceptor` в ваш `Dio` instance, чтобы автоматически логировать HTTP traffic:

```dart
import 'package:dio/dio.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

final dio = Dio();
dio.interceptors.add(SnapbugDioInterceptor());
```

### Конфигурация

```dart
SnapbugDioInterceptor(
  logBody: true,
  maxBodySize: 512 * 1024,
  isImage: (url) => url.endsWith('.png'),
)
```

### Что не перехватывается

Интерцептор работает только на тех `Dio`, куда добавлен. Не перехватываются
`package:http`, `dart:io HttpClient` и клиенты поверх нативного стека.

### Ручное логирование

Для HTTP-клиентов, отличных от Dio, можно использовать `SnapbugNetwork` напрямую:

```dart
final network = Snapbug.getPlugin<SnapbugNetwork>()!;
final callId = network.generateCallId();

network.logRequest(
  callId: callId,
  url: 'https://api.example.com/data',
  method: 'GET',
  headers: {'Authorization': 'Bearer token'},
);

network.logResponse(
  callId: callId,
  durationMs: 120.0,
  statusCode: 200,
  contentType: 'application/json',
  body: '{"ok": true}',
);
```

## Analytics Plugin

Логируйте analytics events, чтобы видеть их в Snapbug:

```dart
Snapbug.analytics('firebase').logEvents([
  AnalyticsEvent('purchase', properties: {
    'product_id': '42',
    'amount': '9.99',
  }),
  AnalyticsEvent('screen_view', properties: {
    'screen': 'ProductDetail',
  }),
]);
```

Первый аргумент `Snapbug.analytics()` — идентификатор analytics-таблицы, например `'firebase'` или `'mixpanel'`.

## Crash Reporter Plugin

`SnapbugCrashReporter` умеет перехватывать:

- ошибки Flutter framework через `FlutterError.onError`
- необработанные platform errors через `PlatformDispatcher.instance.onError`
- isolate errors через `Isolate.current.addErrorListener`

Также ошибки можно отправлять вручную:

```dart
try {
  // risky operation
} catch (e, stack) {
  SnapbugCrashReporter.reportError(e, stack);
}
```

## Logs Plugin

На **Android** логи ловит нативный SDK из logcat (включая `print` из Dart — он пишет
в тег `flutter`) — на Dart-стороне ничего делать не нужно.

На **iOS** Flutter-движок шлёт Dart-вывод в os_log, мимо stdout, поэтому `SnapbugLogs`
форвардит его сам: `debugPrint` (а с ним и дампы Flutter framework-ошибок со стектрейсами)
хукается автоматически в `Snapbug.start()`; для перехвата обычного `print()` оберните
запуск зоной:

```dart
runZonedGuarded(() async {
  await Snapbug.start();
  runApp(const MyApp());
}, (error, stack) {
  SnapbugCrashReporter.reportError(error, stack);
}, zoneSpecification: SnapbugLogs.zoneSpecification());
```

## Dashboard Plugin

```dart
Snapbug.getPlugin<SnapbugDashboard>()!
    .section('flutter-demo', 'Demo feed')
    .text('ticks', '42')
    .json('state', '{"running": true}')
    .push();
```

Интерактивные элементы (кнопки, формы) из Dart пока не поддерживаются.

## Custom Server Host

По умолчанию SDK подключается к `localhost`. Чтобы использовать другой host:

```dart
await Snapbug.updateServerHost('192.168.1.100');
```

## Как это работает

```text
Flutter App -- native bridge --> Snapbug Android/iOS SDK --> приложение Snapbug на компьютере
```

Flutter plugin общается с нативным Snapbug SDK через method channel. Нативный SDK подключается к приложению Snapbug на компьютере по 6-значному коду / QR через relay: на Android данные идут по прямому каналу WebRTC, на iOS — через relay. Подробно: https://snapbug.ai/docs/data-flow.

## Requirements

| Requirement | Version |
|---|---|
| Dart SDK | >= 3.5.4 (проверено на Flutter 3.24) |
| Dio | >= 5.0.0 |
| Android minSdk | 23 |
| Android compileSdk / AGP / Gradle / Kotlin Gradle plugin | 36 / 8.6.0 / 8.7 / 2.2 |
| iOS | >= 15.0 (симуляторы — только Apple silicon) |

## License

```text
Copyright 2025 Snapbug

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
