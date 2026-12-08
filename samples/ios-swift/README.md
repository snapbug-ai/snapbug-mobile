# Snapbug iOS Sample App

Пример приложения на чистом Swift/SwiftUI, демонстрирующий работу Snapbug SDK.

## Настройка

1. Соберите KMP XCFramework (из корня репозитория):
   ```bash
   ./scripts/build-xcframework.sh
   ```

2. Откройте `SampleApp.xcodeproj` в Xcode — локальный Swift Package
   `../../SnapbugDebugFeedbackSwift` уже подключён к проекту.

3. Соберите и запустите приложение на iOS Simulator или устройстве.
   - **Симулятор**: host указывать не нужно — SDK по умолчанию коннектится к `localhost:9023`.
   - **Физическое устройство**: передайте LAN-IP вашего Mac через `serverHost` в `Snapbug.start(config:)`.

### Локальный SDK или опубликованный

По умолчанию демка линкует `SnapbugSDK.xcframework` из вашего рабочего дерева — то,
что нужно при разработке. Переменная `SNAPBUG_SDK_SOURCE=release` переключает её на
XCFramework из GitHub Releases: шаг 1 тогда не нужен вовсе, SPM скачает артефакт сам
и сверит контрольную сумму.

```bash
# собрать демку против опубликованной версии, без Gradle
SNAPBUG_SDK_SOURCE=release xcodebuild -project samples/ios-swift/SampleApp.xcodeproj \
  -scheme SampleApp -sdk iphonesimulator \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro' build

# то же самое в Xcode — переменную читает резолвер пакетов, а не приложение,
# поэтому задавать её в схеме бесполезно, Xcode нужно запускать из этой же оболочки
SNAPBUG_SDK_SOURCE=release open samples/ios-swift/SampleApp.xcodeproj
```

Это единственный способ проверить, что скачивают пользователи: всё остальное в
репозитории собирается против рабочего дерева. Версия и контрольная сумма заданы в
`SnapbugDebugFeedbackSwift/Package.swift`. При переключении режима сбросьте кэш
пакетов (File ▸ Packages ▸ Reset Package Caches), иначе Xcode оставит ранее
разрешённый бинарник.

## Использование

```swift
import Snapbug

// В AppDelegate или при инициализации приложения:
Snapbug.start()

// С локальной конфигурацией:
Snapbug.start(config: .init(
    serverHost: "192.168.1.42",
    screenNameProvider: { MyRouter.currentScreen },
    appVersion: "1.0"
))
```

Без LAN (удалённо) — введите в меню оверлея 6-значный код или отсканируйте QR из приложения Snapbug на компьютере вместо указания локального host; с `projectKey: "sb_pub_…"` телефон подключается сам через лобби проекта. В сэмпле `Snapbug.start` обёрнут в `#if DEBUG` вместе с `SnapbugAppDelegate` (quick action по иконке).

## Возможности

Повторяет Android-пример `sample-android-only`:

- тестовые HTTP-запросы через `SnapbugURLSession` (вкладка Network)
- показ диалога
- отправка analytics event
- запись в `UserDefaults` (вкладка SharedPrefs)
- кнопка для крэша
- кнопки «send table event», «Insert dog in DB» и «grpc test» на iOS пока только показывают тост
- тоггл «Demo mode» (по умолчанию включён): фоновый `DemoFeed` раз в 3–10 с шлёт логи,
  analytics, сеть (+ картинки), prefs, запись файлов и живую секцию Dashboard
- список изображений с `picsum.photos`
- логи: `print` (stdout) и `NSLog` (stderr) стримятся в инспектор Logs-плагином
  (`os_log`/`Logger` идут мимо stdio и не перехватываются)
