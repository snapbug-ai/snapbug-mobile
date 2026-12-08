# Snapbug Web Sample (Kotlin/Wasm)

Демо веб-приложения с Snapbug SDK, собранного в WebAssembly (`wasmJs`-таргет).

## Запуск

```bash
cd samples/web
./gradlew wasmJsBrowserDevelopmentRun   # dev-сервер на http://localhost:8080
```

SDK подключается к приложению Snapbug на компьютере напрямую по `ws://localhost:9023` (как
Android/iOS-устройство). Для удалённого подключения на странице есть форма «relay host + код
комнаты» — она вызывает `Snapbug.instance?.updateRelay(relayHost, roomCode)` (замена сканированию
QR) и запоминает пару, так что следующая загрузка страницы переподключается сама. Статус
соединения показывается на странице (`connectionState`).

## Что демонстрирует

- **Logs**: перехват `console.log/info/warn/error/debug` (плагин `SnapbugLogs`,
  реализация `BrowserConsoleCollector`) — каждая строка стримится как `logs/logEntry`
- **Analytics**: `Snapbug.analytics("firebase").logEvents(AnalyticsEvent(...))`
- Транспорт — браузерный `WebSocket` (`SnapbugWebSocketClientWasmJs`)

## Инициализация

```kotlin
startSnapbug(SnapbugContext()) {
    install(SnapbugAnalytics)
    install(SnapbugLogs)
}
```

Плагины с платформозависимой натив-частью (DebugFeedback-оверлей, Device,
CrashReporter) на wasm пока не подключены.
