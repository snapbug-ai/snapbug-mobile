# Snapbug SDK — overview

Kotlin Multiplatform debugging SDK (Android + iOS, plus wasmJs for the web SDK). Agent rules live in [`AGENTS.md`](AGENTS.md); user-facing install notes — in [`README.md`](README.md). The module list is `settings.gradle.kts`, dependency versions — `gradle/libs.versions.toml`, product versions — the root `versions.json`.

## Modules

- `:snapbug` (`snapbug-core`) — core plus every built-in plugin: network core + Ktor plugin, database core, analytics, crash reporter, device, deeplinks, files, logs, shared preferences, dashboard, performance, debug feedback (overlay, annotations, report). `:snapbug-no-op` (`snapbug-core-no-op`) — their no-op twins.
- `:snapbug-all` (`snapbug`) / `:snapbug-all-no-op` (`snapbug-no-op`) — the all-in-one artifacts apps depend on.
- `:snapbug-lite` — release-build alternative: shake → screenshot → annotations → upload to the cloud inbox.
- `:report` (`snapbug-report`) — the `.snapbug` report package and the on-device report queue.
- `:annotation` — the shared annotation editor.
- `:network:okhttp-interceptor`, `:network:apollo-interceptor`, `:grpc:*`, `:database:room`, `:database:room3` — third-party integrations (with `-no-op` twins where applicable).
- `:transport-webrtc` (+ `-no-op`) — WebRTC transport for remote sessions.
- `:artboard-gradle-plugin` (`snapbug-artboard-gradle-plugin`, plugin id `ai.snapbug.artboard`) `:artboard-renderer` (`snapbug-artboard-renderer`) and `:artboard-renderer-android` (`snapbug-artboard-renderer-android`, Robolectric backend for Android-only modules) — build-time tooling, not part of the app: render the client's `@Preview` functions into an artboard snapshot for the Inspector's Artboard tab. User docs: `docs/artboard.md`.
- Disabled in `settings.gradle.kts`: `datastores`, `files`, `sharedprefs`, `tables` (and their `-no-op`).

Package root: `io.snapbug.sdk`.
