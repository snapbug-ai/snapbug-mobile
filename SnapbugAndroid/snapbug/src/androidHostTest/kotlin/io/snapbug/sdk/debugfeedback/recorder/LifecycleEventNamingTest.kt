package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Android и iOS обязаны писать одно и то же имя события для «на переднем плане»
 * и «в фоне» — иначе инспектор получает два словаря и фильтр по `onResume` не
 * находит iOS-отчёты (см. [LifecycleEventNames]).
 *
 * Тест, который просто сравнивает [LifecycleEventNames.FOREGROUND] с литералом
 * `"onResume"`, ничего не фиксирует: он падает, только если константу и тест
 * правят в одном и том же коммите, — то есть никогда на практике. Здесь вместо
 * этого читается исходный текст ОБЕИХ платформенных точек эмиссии
 * ([TimelineRecorder] на Android, [IosLifecycleTimeline] на iOS) и проверяется,
 * что каждая из них передаёт в `record(...)` символ `LifecycleEventNames.*`, а
 * не собственный литерал. Это ловит именно тот регресс, который важен: если
 * кто-то на любой из двух платформ вернёт назад строковый литерал
 * (`"onResume"`/`"onPause"`) вместо общей константы, две платформы разъедутся
 * по словарю, и этот тест упадёт. Живёт в `androidHostTest`, а не в
 * `commonTest`, по той же причине, что и `TapLabelPrivacyTest` /
 * `NoOpTimelineParityTest` — `java.io.File` недоступен для Kotlin/Native
 * test-таргетов.
 */
class LifecycleEventNamingTest {

    @Test
    fun `foreground and background constants are distinct`() {
        assertNotEquals(LifecycleEventNames.FOREGROUND, LifecycleEventNames.BACKGROUND)
    }

    @Test
    fun `Android and iOS emit lifecycle transitions through the same shared constants`() {
        val src = findSrcDir()
        val androidSource = File(
            src,
            "androidMain/kotlin/io/snapbug/sdk/debugfeedback/recorder/TimelineRecorder.kt",
        ).readText()
        val iosSource = File(
            src,
            "iosMain/kotlin/io/snapbug/sdk/debugfeedback/recorder/IosLifecycleTimeline.kt",
        ).readText()

        assertLineReferencesConstant(
            source = androidSource,
            file = "TimelineRecorder.kt",
            marker = "onActivityResumed",
            expectedConstant = "LifecycleEventNames.FOREGROUND",
        )
        assertLineReferencesConstant(
            source = androidSource,
            file = "TimelineRecorder.kt",
            marker = "onActivityPaused",
            expectedConstant = "LifecycleEventNames.BACKGROUND",
        )
        assertLineReferencesConstant(
            source = iosSource,
            file = "IosLifecycleTimeline.kt",
            marker = "fun recordForeground",
            expectedConstant = "LifecycleEventNames.FOREGROUND",
        )
        assertLineReferencesConstant(
            source = iosSource,
            file = "IosLifecycleTimeline.kt",
            marker = "fun recordBackground",
            expectedConstant = "LifecycleEventNames.BACKGROUND",
        )
    }

    /**
     * Находит строку, где встречается [marker] (объявление функции/оверрайда),
     * и требует, чтобы та же строка содержала [expectedConstant]. Обе точки
     * эмиссии в этом кодовом дереве однострочные (`= record(a, ...)` на
     * Android, `= record(LifecycleEventNames...)` на iOS), поэтому «та же
     * строка» — не хрупкое допущение, а факт текущего форматирования; если оно
     * когда-нибудь изменится, тест упадёт с понятным сообщением, а не молча
     * пройдёт вхолостую.
     */
    private fun assertLineReferencesConstant(
        source: String,
        file: String,
        marker: String,
        expectedConstant: String,
    ) {
        val line = source.lineSequence().firstOrNull { it.contains(marker) }
            ?: fail("Could not find '$marker' in $file — source layout changed, update this test.")
        assertTrue(
            line.contains(expectedConstant),
            "$file: expected the line containing '$marker' to reference $expectedConstant, but got:\n$line",
        )
    }

    private fun findSrcDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "snapbug/src")
            if (candidate.isDirectory) return candidate
            val local = File(dir, "src/androidMain")
            if (local.isDirectory) return File(dir, "src")
            dir = dir.parentFile
        }
        fail("snapbug/src not found from ${File("").absolutePath}")
    }
}
