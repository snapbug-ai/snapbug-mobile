package io.snapbug.sdk.debugfeedback.recorder

/**
 * Решает, должен ли платформенный View/UIKit-путь записать тап сам.
 *
 * Пока смонтирован `SnapbugTimelineRoot` ([TapTargetRegistry.isComposeRootActive]
 * поднят), тап уже записывает сама Compose-обёртка — с точной подписью из
 * [TapTargetRegistry]. Если вдобавок запишет и платформенный перехватчик
 * (Android — `Window.Callback` в `TimelineRecorder`, iOS —
 * `UITapGestureRecognizer` в `UiKitTapCapture`), один тап задвоится: раз с
 * полезной подписью, раз с бесполезной `AndroidComposeView`/`null`. На хостах
 * без обёртки флаг всегда опущен, и платформенный путь работает как раньше.
 *
 * Общая для Android и iOS намеренно: до этой правки оба перехватчика несли
 * одну и ту же инвертированную-булеву проверку каждый по отдельности —
 * Android её выделял в чистую функцию и закреплял тестом, iOS ту же проверку
 * держал инлайном внутри `@ObjCAction`-обработчика без единого теста. Один
 * источник истины закрывает класс регрессий «будущий рефакторинг тихо роняет
 * проверку на одной из двух платформ, а зелёный сьют молчит».
 */
internal fun shouldRecordPlatformTap(composeRootActive: Boolean): Boolean = !composeRootActive
