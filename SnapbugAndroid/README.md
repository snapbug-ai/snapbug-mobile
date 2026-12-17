# Snapbug Android SDK

[![Maven Central](https://img.shields.io/maven-central/v/ai.snapbug/snapbug.svg)](https://central.sonatype.com/artifact/ai.snapbug/snapbug)

Snapbug Android — основной Kotlin Multiplatform SDK, который используется в Android, iOS, веб (wasmJs), Flutter и React Native интеграциях в этом репозитории.

## Что он дает

- однострочный запуск SDK через `Snapbug.start(...)`
- встроенные плагины для network, analytics, crash reporting, logs, database, deeplinks, device info и debug feedback
- опциональные no-op артефакты для release-сборок
- `ai.snapbug:snapbug-lite` — альтернатива no-op для release: shake / `Snapbug.report()` → скриншот → аннотации → HTTPS-загрузка в облачный inbox, без инспектора (конфиг через `<meta-data>` `ai.snapbug.KEY` / `ai.snapbug.SERVER`)
- transport для local mode и room-code WebRTC pairing

## Установка

```kotlin
dependencies {
    debugImplementation("ai.snapbug:snapbug:1.0.17")
    releaseImplementation("ai.snapbug:snapbug-no-op:1.0.17")
}
```

Version catalog:

```toml
[versions]
snapbug = "1.0.17"

[libraries]
snapbug = { module = "ai.snapbug:snapbug", version.ref = "snapbug" }
snapbug-no-op = { module = "ai.snapbug:snapbug-no-op", version.ref = "snapbug" }
```

Maven Central показывает ещё и `1.0.0` — это случайная загрузка, а не новый релиз; не используйте её.

Минимальный тулчейн приложения: `minSdk` 23, `compileSdk` 36, Android Gradle plugin 8.6.0,
Gradle 8.7, Kotlin Gradle plugin 2.2.

## Запуск

В `onCreate()` launcher-`Activity` (не `Application`):

```kotlin
Snapbug.start(this)
```

С конфигурацией:

```kotlin
Snapbug.start(this) {
    overlay = OverlayMode.BUBBLE
    crashReporter { catchFatalErrors = true }
    database { room() }
    debugFeedback { screenNameProvider = { currentScreen } }
}
```

## Что уже входит в all-in-one

`ai.snapbug:snapbug` и `ai.snapbug:snapbug-no-op` уже содержат интеграции OkHttp
(`SnapbugOkhttpInterceptor`), Ktor (`SnapbugKtorPlugin`), gRPC lite
(`io.snapbug.sdk.grpc.lite.SnapbugGrpcInterceptor`) и Room 2.x / 3.x (`snapbugRegisterDatabase`) —
нужен только код, без дополнительных зависимостей. Отдельные артефакты
(`snapbug-okhttp-interceptor`, `snapbug-grpc-interceptor-lite`, `snapbug-database-room`, …) рядом с all-in-one в release дают `Duplicate class`.

Отдельно подключаются только модули, которых в all-in-one нет:

- `ai.snapbug:snapbug-apollo-interceptor` (+ `-no-op`) — Apollo GraphQL
- `ai.snapbug:snapbug-grpc-interceptor` — gRPC с полным protobuf-java (no-op варианта нет, только debug)

## Клиенты

SDK подключается к приложению Snapbug на компьютере (демон `:9090`) по 6-значному коду или QR:
связь устанавливается через relay, данные на Android идут по прямому каналу WebRTC (на iOS, в вебе
и при недоступности WebRTC — через relay). Подробно: https://snapbug.ai/docs/data-flow.

## Структура модуля

- `snapbug/` - core SDK со всеми плагинами: сеть (включая Ktor), БД, аналитика, крэши, логи, файлы, deeplinks, overlay, room code и report capture; `snapbug-no-op/` - его no-op двойник
- `snapbug-all/`, `snapbug-all-no-op/` - all-in-one public artifacts (`snapbug`, `snapbug-no-op`)
- `snapbug-lite/` - release-вариант с отправкой отчётов в облачный inbox
- `annotation/` - общий редактор аннотаций
- `transport-webrtc/` - WebRTC-транспорт для удалённых сессий (входит в all-in-one)
- `report/` - пакет отчёта `.snapbug` и общий код отчёта SDK и `snapbug-lite`
- `network/` - OkHttp и Apollo interceptors
- `grpc/` - gRPC interceptors
- `database/` - Room integrations
- `artboard-gradle-plugin/`, `artboard-renderer/`, `artboard-renderer-android/` - Gradle-плагин `ai.snapbug.artboard`: снимает кадры `@Preview` приложения для вкладки «Артборд» Инспектора; работает только в сборке, в приложение не попадает ([docs/artboard.md](../docs/artboard.md))

Пользовательская документация и platform docs находятся в корневой директории [`docs/`](../docs/).
