# Snapbug React Native example

Пример приложения (React Native 0.85.1, Node ≥ 22.11) с `snapbug-react-native`. Пакет ставится из
рабочего дерева: `"snapbug-react-native": "file:../../SnapbugReactNative"`. App ID —
`com.snapbugrnexample`.

Вся интеграция — в `App.tsx`: `Snapbug.start()` поднимает и нативный SDK (в `MainActivity` /
`AppDelegate` кода Snapbug нет), `patchFetch()` включает перехват `fetch` для вкладки Network.

## Запуск

```sh
npm install
npm start            # Metro
npm run android      # в другом терминале
npm run ios          # перед первым запуском: bundle install && bundle exec pod install (в ios/)
```

## Какой SDK линкуется

- **Android** — `ai.snapbug:snapbug` (debug) / `ai.snapbug:snapbug-no-op` (release) в
  `android/app/build.gradle`. Пример — локальная площадка, поэтому версия там `version`, а не
  `published` из `versions.json` (её ведёт `scripts/sync-versions.mjs`): перед сборкой положите
  SDK в mavenLocal (`cd SnapbugAndroid && ./gradlew :snapbug-all:publishToMavenLocal
  :snapbug-all-no-op:publishToMavenLocal -Psigning.required=false`). Другая версия —
  `-PsnapbugSdkVersion=<версия>`.
- **iOS** — по умолчанию под `Snapbug` с CocoaPods trunk. С `SNAPBUG_SDK_SOURCE=local` под
  `snapbug-react-native` берёт `ios/Frameworks/SnapbugSDK.xcframework` пакета, собранный
  `./scripts/build-xcframework.sh` из корня репозитория. Как выглядит релизная пара
  `Snapbug` / `Snapbug-no-op` в приложении — закомментированный пример в `ios/Podfile`.

Подробности интеграции — [`SnapbugReactNative/README.md`](../../SnapbugReactNative/README.md).
