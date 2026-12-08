package io.snapbug.sdk.debugfeedback.shake

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `DebugFeedbackConfig` живого модуля и no-op обязаны совпадать поле в поле,
 * включая порядок и дефолты: потребитель меняет только артефакт
 * (`debugImplementation` / `releaseImplementation`) и не трогает код.
 * Рассинхрон ломает ТОЛЬКО release-сборку — то есть у потребителя, а не у нас.
 *
 * Это проверка исходного текста, как и NoOpTimelineParityTest: список полей
 * `DebugFeedbackConfig` читается из ЖИВОГО модуля, поэтому тест начинает падать
 * только если no-op ЗАБЫЛИ обновить следом; уровни `ShakeSensitivity`, наоборот,
 * зафиксированы литералом намеренно — это фиксированный набор из трёх, а не
 * то, что может легитимно разрастись.
 */
class ConfigNoOpParityTest {

    @Test
    fun `no-op DebugFeedbackConfig mirrors every field of the live one`() {
        val root = findRepoDir()
        val live = readConfigFields(
            File(root, "snapbug/src/mobileMain/kotlin/io/snapbug/sdk/debugfeedback/DebugFeedbackConfig.kt"),
        )
        val noOp = readConfigFields(
            File(root, "snapbug-no-op/src/commonMain/kotlin/io/snapbug/sdk/debugfeedback/DebugFeedbackConfig.kt"),
        )

        assertTrue(live.isNotEmpty(), "не удалось прочитать поля живого DebugFeedbackConfig")
        assertEquals(live, noOp, "no-op DebugFeedbackConfig разошёлся с живым")
    }

    @Test
    fun `iOS preference still distinguishes an absent key from a stored false`() {
        // Сторож против «упрощения» до одного boolForKey. NSUserDefaults.boolForKey
        // возвращает false и для сохранённого false, и для отсутствующего ключа, поэтому
        // без проверки objectForKey дефолт true молча превращается в false у каждого, кто
        // тоггл ни разу не трогал. Такая регрессия компилируется и проходит весь остальной
        // набор тестов, а поднять настоящий NSUserDefaults в host-тесте нельзя — поэтому
        // контракт пиннится по исходному тексту, как это уже делает NoOpTimelineParityTest.
        val root = findRepoDir()
        val file = File(
            root,
            "snapbug/src/iosMain/kotlin/io/snapbug/sdk/debugfeedback/shake/ShakePreference.ios.kt",
        )
        if (!file.isFile) fail("нет файла: ${file.path}")
        // Комментарии вырезаются ДО поиска. Над isEnabled() висит пояснение, где оба
        // токена упомянуты в ТОМ ЖЕ порядке, что и в коде ниже; без вырезания indexOf
        // находит их в комментарии, и сторож сверяет порядок СЛОВ, а не порядок вызовов —
        // то есть проходит и с вернувшимся багом. Ровно так он и был написан сначала.
        val code = file.readText()
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }

        assertTrue(
            code.lines().none { it.trimStart().startsWith("//") },
            "вырезание комментариев сломалось — сторож снова сверял бы комментарий",
        )
        assertTrue(
            code.contains("objectForKey"),
            "ShakePreference.ios.kt потерял проверку objectForKey — дефолт true сломан",
        )
        val objectForKeyAt = code.indexOf("objectForKey")
        val boolForKeyAt = code.indexOf("boolForKey")
        assertTrue(boolForKeyAt > 0, "ShakePreference.ios.kt больше не читает boolForKey")
        assertTrue(
            objectForKeyAt < boolForKeyAt,
            "objectForKey обязан проверяться ДО boolForKey, иначе отсутствующий ключ " +
                "неотличим от сохранённого false",
        )
    }

    @Test
    fun `no-op DebugFeedbackConfigBuilder mirrors every field of the live one`() {
        // Global Constraint плана: любое новое поле DebugFeedbackConfigBuilder обязано
        // появиться в DebugFeedbackNoOpConfig — иначе ломается ТОЛЬКО release-сборка
        // потребителя snapbug-all-no-op, что молча не заметит ни один тест этого модуля.
        val root = findRepoDir()
        val live = readClassVarFields(
            File(root, "snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"),
            className = "DebugFeedbackConfigBuilder",
        )
        val noOp = readClassVarFields(
            File(root, "snapbug-all-no-op/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"),
            className = "DebugFeedbackNoOpConfig",
        )

        assertTrue(live.isNotEmpty(), "не удалось прочитать поля живого DebugFeedbackConfigBuilder")
        assertEquals(live, noOp, "DebugFeedbackNoOpConfig разошёлся с DebugFeedbackConfigBuilder")
    }

    /**
     * `snapbug-all` не имеет собственного test source set (`withHostTest {}` не настроен
     * на android-таргете этого модуля), поэтому настоящий поведенческий тест — вызвать
     * `Snapbug.start()` с `OverlayMode.NONE` и проверить построенный `DebugFeedbackConfig` —
     * недостижим без правки build-файла, которая вне полномочий этой сессии. Это заведомо
     * СЛАБЕЕ поведенческого теста: сторож ловит удаление строки-гейта в исходнике, но
     * ничего не говорит о том, что построенный в рантайме конфиг реально совпадает с тем,
     * что здесь написано. И этого достаточно как дешёвая растяжка на регресс, пока
     * `snapbug-all` не обзаведётся своим test source set.
     */
    @Test
    fun `shake is gated to OverlayMode BUBBLE in SnapbugStart's start()`() {
        val root = findRepoDir()
        val file = File(root, "snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
        if (!file.isFile) fail("нет файла: ${file.path}")
        // Комментарии вырезаются ДО поиска — тем же способом, что и iOS-сторож выше.
        // Без вырезания indexOf мог бы найти токены в комментарии над гейтом и молча
        // проходить даже после того, как саму строку с гейтом удалили из кода.
        val code = file.readText()
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .lineSequence()
            .joinToString("\n") { it.substringBefore("//") }

        assertTrue(
            code.lines().none { it.trimStart().startsWith("//") },
            "вырезание комментариев сломалось — сторож снова сверял бы комментарий",
        )

        val bubbleCheckAt = code.indexOf("config.overlay == OverlayMode.BUBBLE")
        assertTrue(
            bubbleCheckAt >= 0,
            "SnapbugStart.kt потерял проверку config.overlay == OverlayMode.BUBBLE",
        )

        val shakeOffAt = code.indexOf("shakeToOpen = false", bubbleCheckAt)
        assertTrue(
            shakeOffAt in bubbleCheckAt..(bubbleCheckAt + 120),
            "shakeToOpen = false обязан идти в той же ветке, что и проверка " +
                "OverlayMode.BUBBLE — похоже, гейт удалили или развели по коду",
        )
    }

    @Test
    fun `no-op exposes ShakeSensitivity with the same constants`() {
        val root = findRepoDir()
        val live = readEnumConstants(
            File(root, "snapbug/src/mobileMain/kotlin/io/snapbug/sdk/debugfeedback/shake/ShakeSensitivity.kt"),
        )
        val noOp = readEnumConstants(
            File(root, "snapbug-no-op/src/commonMain/kotlin/io/snapbug/sdk/debugfeedback/shake/ShakeSensitivity.kt"),
        )
        assertEquals(
            listOf("LOW", "MEDIUM", "HIGH"),
            live,
            "живой ShakeSensitivity разошёлся с тремя уровнями чувствительности из плана",
        )
        assertEquals(live, noOp, "no-op ShakeSensitivity разошёлся с живым")
    }

    /**
     * Возвращает строки объявлений полей data-класса: имя + тип + дефолт,
     * с схлопнутыми пробелами. KDoc и комментарии отбрасываются.
     */
    private fun readConfigFields(file: File): List<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        return file.readLines()
            .map { it.trim() }
            .filter { it.startsWith("val ") }
            .map { it.removeSuffix(",").replace(Regex("\\s+"), " ") }
    }

    /**
     * Возвращает объявления `var` из тела ОДНОГО класса в файле, где несколько
     * классов живут бок о бок (`snapbug-all`/`snapbug-all-no-op`'s `SnapbugStart.kt`) —
     * поэтому, в отличие от [readConfigFields], сначала находит границы тела класса
     * по балансу фигурных скобок, а не фильтрует весь файл: иначе поля СОСЕДНИХ
     * классов (`SnapbugStartConfig` и другие No-op-стабы в том же файле) попали бы
     * в список и тест сравнивал бы не то с не тем.
     */
    private fun readClassVarFields(file: File, className: String): List<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        val text = file.readText()
        val classAt = text.indexOf("class $className")
        if (classAt < 0) fail("не нашёл class $className в ${file.path}")
        val bodyStart = text.indexOf('{', classAt)
        if (bodyStart < 0) fail("не нашёл тело class $className в ${file.path}")

        var depth = 0
        var bodyEnd = -1
        for (i in bodyStart until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        bodyEnd = i
                        break
                    }
                }
            }
        }
        if (bodyEnd < 0) fail("не нашёл конец тела class $className в ${file.path}")

        return text.substring(bodyStart + 1, bodyEnd)
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("var ") }
            .map { it.removeSuffix(",").replace(Regex("\\s+"), " ") }
            .toList()
    }

    private fun readEnumConstants(file: File): List<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        return Regex("^\\s*(LOW|MEDIUM|HIGH)\\b", RegexOption.MULTILINE)
            .findAll(file.readText())
            .map { it.groupValues[1] }
            .toList()
    }

    /** Поднимается от рабочей директории теста до каталога SnapbugAndroid. */
    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug").isDirectory &&
                File(dir, "snapbug-no-op").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
