# Snapbug (iOS Swift Package)

Swift Package wrapper вокруг `SnapbugSDK.xcframework` (KMP iOS-таргет). Даёт
однострочную инициализацию SDK + debug feedback оверлея для iOS-приложений.

## Установка

> Пользуетесь ИИ-агентом для кода? `npx skills add snapbug-ai/skills`, затем попросите его добавить Snapbug — или дайте ему ссылку https://snapbug.ai/llms-full.txt.

Опубликованный SDK ставится:

- через CocoaPods: `Snapbug` для Debug + релизный двойник `Snapbug-no-op` (ничего не делает) или
  `Snapbug-lite` (шейк / `Snapbug.report()` → шторка отчёта → облачный inbox проекта; ключ —
  `SnapbugKey` в Info.plist), `platform :ios, '15.0'` — см.
  [docs/ios-sdk.md](../docs/ios-sdk.md#интеграция-через-cocoapods);
- через SPM: публичный пакет [`snapbug-ai/snapbug-ios`](https://github.com/snapbug-ai/snapbug-ios)
  (URL монорепозитория в SPM не подходит — `Package.swift` лежит в подкаталоге). У SPM
  release-двойника нет: вызов SDK оборачивайте в `#if DEBUG`.

Только для нативных (UIKit/SwiftUI) приложений: в Compose Multiplatform-приложении этот путь даёт
duplicate symbols — там SDK подключается KMP-путём (см. docs/ios-sdk.md).

Локальный пакет (для разработки SDK):

```swift
.package(path: "../SnapbugDebugFeedbackSwift")
```

Собрать xcframework перед первым использованием (из корня репозитория):

```bash
./scripts/build-xcframework.sh          # SnapbugSDK.xcframework рядом с Package.swift
./scripts/build-xcframework.sh --lite   # lite/SnapbugSDK.xcframework (вариант Snapbug-lite)
```

Какой бинарь линкует пакет, выбирает переменная `SNAPBUG_SDK_SOURCE` (читается при резолве
пакетов, поэтому Xcode надо запускать из шелла с ней, затем Reset Package Caches): не задана /
`local` — локальная сборка, `release` — XCFramework из GitHub Releases (`releaseVersion` +
`releaseChecksum` в `Package.swift`), `lite` — локальный lite-вариант.

## Snapbug.start()

Один раз при старте: SwiftUI — в `App.init()`, UIKit — в
`application(_:didFinishLaunchingWithOptions:)`. SDK сам дожидается первой window scene и
цепляет к ней пузырь (на SDK 0.1.1 пузырь при таком старте не появлялся — обновитесь до 1.0.1).

```swift
import Snapbug
import SwiftUI

@main
struct MyApp: App {
    init() { Snapbug.start() }

    var body: some Scene {
        WindowGroup { ContentView() }
    }
}
```

Info.plist: нужны `NSMicrophoneUsageDescription` и `NSCameraUsageDescription` (при
`GENERATE_INFOPLIST_FILE = YES` — build settings `INFOPLIST_KEY_NSMicrophoneUsageDescription` /
`INFOPLIST_KEY_NSCameraUsageDescription`), иначе iOS убивает приложение при обращении к
микрофону или камере.

Вызов без конфига и с конфигом:

```swift
import Snapbug

Snapbug.start()

// С конфигурацией:
Snapbug.start(config: .init(
    serverHost: "192.168.1.42",           // LAN-IP Mac для физического устройства (nil/"localhost" — для симулятора)
    projectKey: "sb_pub_…",               // ключ проекта: автоподключение через лобби, без QR/кода
    screenNameProvider: { MyRouter.currentScreen },
    appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String
))
```

`Snapbug.start(config:)` устанавливает все плагины SDK (DebugFeedback, Analytics,
CrashReporter, Device, Network, Logs, Performance, Files, Preferences, Dashboard) и
запускает debug feedback оверлей одним вызовом.

Шейк (`shakeToOpen`, по умолчанию включён) делает скриншот и открывает шторку отчёта. С SDK 1.0.9
пузыря на экране по умолчанию нет: он появляется только на время записи экрана (красный, с
таймером, тап — стоп), а без шейка шторку открывает quick action на иконке. Держать пузырь
всегда — опция SDK `alwaysShowBubble` (в конфиг обёртки придёт вместе с выпуском SDK 1.0.9; в 1.0.8
пузырь показывался после первого шейка). `ownRelayHost` — свой relay (self-hosted Snapbug):
набранный код и лобби проекта идут только туда.

С SDK 1.0.9 (ещё не вышел) цвета шторки отчёта настраиваются без кода — ключами Info.plist
`SnapbugSheetTheme` (`dark` / `light` / `system`) и `SnapbugAccent` (`#RRGGBB`); их читают и
`Snapbug`, и `Snapbug-lite`. Поле в `Config` обёртки появится вместе с выпуском 1.0.9.

## Home Screen Quick Action (long-press по иконке)

`Snapbug.start()` по умолчанию регистрирует пункт «Snapbug» в меню long-press по
иконке приложения — тап открывает debug-меню оверлея (как тап по плавающей кнопке).
Отключить: `Snapbug.start(config: .init(registerHomeScreenShortcut: false))`.

Чтобы тап **обрабатывался**, приложение должно пробросить событие в SDK. Два пути:

**SwiftUI без своего делегата — одна строка:**
```swift
@main
struct MyApp: App {
    @UIApplicationDelegateAdaptor(SnapbugAppDelegate.self) var snapbugDelegate
    init() { Snapbug.start() }
    var body: some Scene { WindowGroup { ContentView() } }
}
```

**Приложение со своим scene delegate — ручной вызов:**
```swift
func windowScene(_ ws: UIWindowScene,
                 performActionFor item: UIApplicationShortcutItem,
                 completionHandler: @escaping (Bool) -> Void) {
    completionHandler(Snapbug.handleShortcut(item))   // warm start
}
func scene(_ scene: UIScene, willConnectTo s: UISceneSession,
           options opts: UIScene.ConnectionOptions) {
    if let item = opts.shortcutItem {                 // cold start
        DispatchQueue.main.async { _ = Snapbug.handleShortcut(item) }
    }
}
```

Ограничение: меню открывается, только когда оверлей включён (`enabled: true`, дефолт).
На iOS quick action всегда сперва выводит приложение на передний план — запись/скриншот
идут, только пока приложение активно.
