# snapbug_flutter_example

Demonstrates the `snapbug_flutter` plugin: `await Snapbug.start()` in `main()` (inside
`runZonedGuarded`, errors go to `SnapbugCrashReporter.reportError`), a `Dio` client with
`SnapbugDioInterceptor`, analytics events, logs, and a "demo mode" (`lib/demo_feed.dart`, on by
default) that keeps the Snapbug tabs alive — logs, analytics, network with images, shared
preferences, file writes and a live Dashboard section every few seconds.

```bash
flutter run                  # or: flutter build apk --debug
```

App ID: `io.snapbug.sdk.snapbug_flutter_example`.

On Android the example is a local playground: `android/app/build.gradle` links the SDK version
the repository is building now, so publish it to mavenLocal first
(`cd SnapbugAndroid && ./gradlew :snapbug-all:publishToMavenLocal
:snapbug-all-no-op:publishToMavenLocal -Psigning.required=false`), or pick another one with the Gradle property
`snapbugSdkVersion` (`-PsnapbugSdkVersion=<version>` for a direct Gradle run).
