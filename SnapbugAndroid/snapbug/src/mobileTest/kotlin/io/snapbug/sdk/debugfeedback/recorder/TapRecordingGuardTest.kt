package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Пока `SnapbugTimelineRoot` смонтирован ([TapTargetRegistry.isComposeRootActive]
 * поднят), Compose-обёртка сама пишет тап с точной подписью из
 * [TapTargetRegistry] — платформенный путь (Android [TimelineRecorder], iOS
 * `UiKitTapCapture`) обязан промолчать, иначе один тап на Compose-хосте
 * задваивается: раз с полезной подписью из реестра, раз с бесполезной.
 * Флаг снимает `DisposableEffect` в `SnapbugTimelineRoot` при выходе из
 * композиции — на хостах без обёртки он всегда опущен, и платформенный путь
 * работает как раньше.
 *
 * Общий тест на общей функции: раньше эта же булева логика была продублирована
 * в двух местах — Android её закреплял тестом, iOS держал ту же проверку
 * инлайном без единого теста, и будущий рефакторинг мог тихо уронить её
 * именно на непроверенной платформе.
 */
class TapRecordingGuardTest {

    @Test
    fun `platform tap path records when no Compose root is active`() {
        assertTrue(shouldRecordPlatformTap(composeRootActive = false))
    }

    @Test
    fun `platform tap path stays silent while a Compose root owns tap recording`() {
        assertFalse(shouldRecordPlatformTap(composeRootActive = true))
    }
}
