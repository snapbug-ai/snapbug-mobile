# Snapbug React Native SDK

[![npm version](https://img.shields.io/npm/v/snapbug-react-native.svg)](https://www.npmjs.com/package/snapbug-react-native)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![React Native](https://img.shields.io/badge/React%20Native-%3E%3D0.73.0-61dafb.svg)](https://reactnative.dev/)

SDK для debug inspection в React Native-приложениях. Позволяет смотреть network requests, analytics events, crashes и другие данные в приложении Snapbug на компьютере (или в Chrome-расширении Snapbug).

## Возможности

- **Network Inspector** -- автоматический перехват `fetch` с логированием request/response
- **Analytics** -- пересылка analytics events из любого provider-а
- **Crash Reporter** -- захват необработанных JS-исключений
- **Logs** -- `console.log/info/warn/error/debug` в реальном времени в инспекторе

## Установка

> Пользуетесь ИИ-агентом для кода? `npx skills add snapbug-ai/skills`, затем попросите его добавить Snapbug — или дайте ему ссылку https://snapbug.ai/llms-full.txt.

```bash
npm install snapbug-react-native
# или
yarn add snapbug-react-native
```

С линейки 1.0.x версия пакета совпадает с версией нативного SDK, который он приносит. Исключение —
старый `snapbug-react-native` 0.1.0: он приносит SDK 0.1.1 (см. известную проблему ниже).
Версию пакета выбирает менеджер пакетов.

### iOS

```bash
cd ios && bundle exec pod install   # или просто pod install, если в проекте нет Gemfile
```

Нативный SDK приезжает подом `Snapbug` с CocoaPods trunk. Для release-сборки добавьте no-op
двойник — см. [Release-сборка](#release-сборка).

### Android

Native module подключается автоматически через React Native CLI, а `ai.snapbug:snapbug` тянется с
Maven Central — `ai.snapbug:*` в Gradle добавлять не нужно. `minSdkVersion` в
`android/build.gradle` — не ниже 24. Минимальный тулчейн Android-части (шаблоны старых версий,
например React Native 0.73, ниже него):

| Что | Минимум | Где |
|---|---|---|
| `compileSdk` | 36 | `android/app/build.gradle(.kts)` |
| Android Gradle plugin | 8.6.0 | `android/settings.gradle(.kts)` или `android/build.gradle` |
| Gradle wrapper | 8.7 | `android/gradle/wrapper/gradle-wrapper.properties` |
| Kotlin Gradle plugin | 2.2 | `org.jetbrains.kotlin.android` или свойство `kotlinVersion` |

**Известная проблема пакета 0.1.0 (SDK 0.1.1).** Нативный SDK 0.1.1
ссылается на `@xml/network_security_config`, но не содержит этот файл, и debug-сборка падает с
`resource xml/network_security_config ... not found`. Если в
`android/app/src/main/AndroidManifest.xml` уже задан свой `android:networkSecurityConfig`,
ничего делать не нужно. Иначе создайте `android/app/src/debug/res/xml/network_security_config.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Needed by Snapbug SDK 0.1.1 in debug builds; delete after upgrading Snapbug. -->
<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="true">localhost</domain>
        <domain includeSubdomains="true">127.0.0.1</domain>
    </domain-config>
</network-security-config>
```

## Быстрый старт

Инициализируйте SDK в JS-входе приложения (`index.js` / `index.ts` — файл из `main` в
`package.json`, где вызывается `AppRegistry.registerComponent`), до регистрации:

```typescript
import { Snapbug, patchFetch } from 'snapbug-react-native';

// Автоматическое логирование HTTP traffic через fetch — до первого запроса
patchFetch();

// Одна строка — поднимает и нативный SDK, и JS-плагины. Ни Kotlin в MainActivity,
// ни Swift в AppDelegate писать не нужно.
Snapbug.start();
```

Настройки — полями конфига:

```typescript
Snapbug.start({
  serverHost: '192.168.1.42',  // LAN-IP мака для физического устройства; для симулятора и relay — не нужен
  projectKey: 'sb_pub_…',      // ключ проекта: телефон сам подключается через лобби, без QR/кода
  overlay: 'BUBBLE',           // только Android: BUBBLE (по умолчанию; с SDK 1.0.9 пузыря нет — шейк → шторка отчёта, пузырь только во время записи), FAB или NONE
  appVersion: '1.0.0',
});
```

С SDK 1.0.9 (ещё не вышел) цвета шторки отчёта можно задать без кода: Android — `<meta-data>`
`ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`) и `ai.snapbug.ACCENT` (`#RRGGBB`), iOS —
Info.plist `SnapbugSheetTheme` / `SnapbugAccent`. Обёртка пока собирается на опубликованном 1.0.8.

## Network Plugin

Network plugin перехватывает HTTP-запросы через `fetch` и отправляет их в Snapbug.

### Автоматический перехват

```typescript
import { patchFetch, unpatchFetch } from 'snapbug-react-native';

patchFetch();

const response = await fetch('https://api.example.com/data');

unpatchFetch();
```

### Что не перехватывается

Подменяется только `fetch`. Не перехватываются:

- **axios** — в React Native он работает через XHR-адаптер, а не через `fetch`
- прямые вызовы `XMLHttpRequest`
- нативные HTTP-клиенты сторонних библиотек

Ограничения перехвата `fetch`:

- тело запроса логируется, только если это строка; `FormData`, `Blob`, `ArrayBuffer` — нет
- тело ответа не ограничено по размеру
- картинки не отправляются как base64

### Ручное логирование

Для не-`fetch` HTTP clients (включая axios) логируйте запросы и ответы вручную:

```typescript
import { Snapbug, SnapbugNetwork } from 'snapbug-react-native';

const network = Snapbug.getPlugin(SnapbugNetwork);
const callId = network.generateCallId();

network.logRequest({
  callId,
  url: 'https://api.example.com/data',
  method: 'GET',
  headers: { Authorization: 'Bearer ...' },
});

network.logResponse({
  callId,
  durationMs: 120,
  statusCode: 200,
  contentType: 'application/json',
  body: '{"ok":true}',
  headers: { 'content-type': 'application/json' },
});
```

## Analytics Plugin

Пересылайте analytics events в Snapbug:

```typescript
import { Snapbug } from 'snapbug-react-native';

Snapbug.analytics('firebase').logEvents([
  {
    eventName: 'purchase',
    properties: { amount: '9.99', currency: 'USD' },
  },
  {
    eventName: 'screen_view',
    properties: { screen: 'ProductDetail' },
  },
]);
```

Первый аргумент `Snapbug.analytics()` — идентификатор таблицы, например имя analytics provider-а.

## Crash Reporter Plugin

Плагин перехватывает необработанные JS-исключения и отправляет их в Snapbug.

```typescript
import { SnapbugCrashReporter } from 'snapbug-react-native';

new SnapbugCrashReporter({ catchFatalErrors: true });

SnapbugCrashReporter.reportError(new Error('Something went wrong'));
SnapbugCrashReporter.reportError('Custom error message', 'optional stack trace');
```

## Logs Plugin

Логи попадают в инспектор автоматически, ничего вызывать не нужно:

- **Android** — нативный SDK читает logcat; `console.log` из JS виден там под тегом
  `ReactNativeJS`.
- **iOS** — движок RN шлёт `console.*` в os_log мимо stdout, поэтому `SnapbugLogs`
  хукает `console.log/info/warn/error/debug` на JS-стороне (включается в
  `Snapbug.start()` в составе дефолтных плагинов).

## Если стартуете нативный SDK сами

Обычно не нужно: `Snapbug.start()` из JS поднимает и нативную сторону. Собственный старт
нужен, только когда требуется нативная настройка без JS-эквивалента — например объявить
деплинки приложения. Тогда `Snapbug.start()` увидит уже поднятый SDK и лишь подключит
JS-плагины к мосту.

Пакет объявляет SDK как `implementation`, поэтому классы есть в рантайме, но не на
compile-classpath приложения. Чтобы вызвать `Snapbug.start(activity)` из своего кода,
добавьте в `android/app/build.gradle` ровно эту пару строк:

```kotlin
dependencies {
    debugImplementation("ai.snapbug:snapbug:1.0.10")
    releaseImplementation("ai.snapbug:snapbug-no-op:1.0.10")
}
```

Оба артефакта через `api` отдают все плагины. Отдельные артефакты плагинов
(`snapbug-core`, `snapbug-okhttp-interceptor`, `snapbug-transport-webrtc-no-op`, …) добавлять не
нужно — в release они дадут `Duplicate class`.

Вызов — в `MainActivity`, `Snapbug.start` принимает `Activity` (не `Application`):

```kotlin
class MainActivity : ReactActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Snapbug.start(this) {
            overlay = OverlayMode.BUBBLE
            deeplinks { deeplink("myapp://product", label = "Open product") }
        }
    }
}
```

## Настройка iOS

Нативный SDK приезжает подом `Snapbug` с CocoaPods trunk. Trunk с 02.12.2026 только для чтения, поэтому поды заморожены на 1.0.8 — на iOS обёртка работает с нативным SDK 1.0.8, пока не переедет на SPM. Установка:

```bash
cd ios && bundle exec pod install   # или просто pod install, если в проекте нет Gemfile
```

Чтобы собрать против локально собранного XCFramework вместо опубликованного пода:

```bash
./scripts/build-xcframework.sh          # из корня репозитория Snapbug
SNAPBUG_SDK_SOURCE=local pod install    # из ios/ приложения
```

### Release-сборка

На Android релизный двойник подключается сам через `releaseImplementation`. У CocoaPods
такого механизма нет, поэтому добавьте в `ios/Podfile` приложения две строки:

```ruby
# внутри target приложения (например, сразу после config = use_native_modules!)
pod 'Snapbug',       '~> 1.0.8', :configurations => ['Debug']
pod 'Snapbug-no-op', '~> 1.0.8', :configurations => ['Release']
```

Платформа в Podfile — не ниже iOS 15: шаблоны с React Native 0.76 используют
`platform :ios, min_ios_version_supported` (это уже 15.1) — эту строку не трогайте; в более
старых нужен `platform :ios, '15.0'`. Затем `cd ios && bundle exec pod install`. Предупреждение
`'Snapbug' is missing a dependency on 'Snapbug-no-op'` ожидаемо и безвредно: оба пода дают модуль
с именем `Snapbug`.

`Snapbug-no-op` — тот же `import Snapbug` с теми же классами, только каждый вызов пустой.
Нативный модуль компилируется против него без правок, а App Store-сборка не тянет ни
инспектор, ни оверлей: `Snapbug.framework` в бандле — 6.7 МБ вместо 31 МБ. Debug при этом
продолжает собираться с живым SDK.

## API Reference

### `Snapbug`

| Method | Description |
|--------|-------------|
| `Snapbug.start(config)` | Инициализировать SDK с плагинами |
| `Snapbug.stop()` | Остановить SDK и очистить ресурсы |
| `Snapbug.analytics(tableId)` | Получить `AnalyticsBuilder` для указанной таблицы |
| `Snapbug.getPlugin(PluginClass)` | Получить зарегистрированный plugin instance |
| `Snapbug.sendMessage(plugin, method, body)` | Отправить сырое сообщение протокола Snapbug |
| `Snapbug.updateServerHost(host)` | Обновить локальный host и переподключиться |

### Плагины

| Class | Plugin ID | Description |
|-------|-----------|-------------|
| `SnapbugNetwork` | `network` | Логирование HTTP request/response |
| `SnapbugAnalytics` | `Analytics` | Пересылка analytics events |
| `SnapbugCrashReporter` | `CrashReporter` | Захват JS exceptions |
| `SnapbugLogs` | `logs` | `console.*` на iOS (на Android логи читает нативный SDK) |

## Requirements

| Dependency | Version |
|------------|---------|
| React | >= 18.0.0 |
| React Native | >= 0.73.0 |
| Android minSdk | 24 |
| iOS | >= 15.0 |
| Node.js | >= 22.11.0 |

## Как это работает

React Native package пересылает данные в нативный Snapbug SDK. Дальше нативный слой подключается к приложению Snapbug на компьютере по 6-значному коду / QR через relay: на Android данные идут по прямому каналу WebRTC, на iOS — через relay. Подробно: https://snapbug.ai/docs/data-flow.

## License

```text
Copyright 2024 Snapbug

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
