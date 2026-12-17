package io.snapbug.sdk.debugfeedback.shake

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The live and no-op `DebugFeedbackConfig` must match field for field, including order and
 * defaults: consumers swap only the artifact (`debugImplementation` / `releaseImplementation`),
 * so a mismatch breaks only their release build.
 *
 * A source-text check: fields are read from the live module, so the test fails only when the
 * no-op falls behind. The `ShakeSensitivity` levels are pinned as a literal on purpose.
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
        // NSUserDefaults.boolForKey returns false both for a stored false and for a missing
        // key, so without the objectForKey check the default true silently becomes false.
        // NSUserDefaults is unavailable in a host test, so the contract is pinned by source text.
        val root = findRepoDir()
        val file = File(
            root,
            "snapbug/src/iosMain/kotlin/io/snapbug/sdk/debugfeedback/shake/ShakePreference.ios.kt",
        )
        if (!file.isFile) fail("нет файла: ${file.path}")
        // Strip comments first: a comment mentioning both tokens in the same order would
        // otherwise satisfy the check even with the bug back.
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
        // Any new DebugFeedbackConfigBuilder field must also appear in DebugFeedbackNoOpConfig;
        // otherwise only the release build of a snapbug-all-no-op consumer breaks.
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
     * `snapbug-all` has no test source set, so a behavioural test (`Snapbug.start()` with
     * `OverlayMode.NONE`, then inspect the built config) is not possible here. This source check
     * is weaker: it only catches removal of the gate line.
     */
    @Test
    fun `shake is gated to OverlayMode BUBBLE in SnapbugStart's start()`() {
        val root = findRepoDir()
        val file = File(root, "snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
        if (!file.isFile) fail("нет файла: ${file.path}")
        // Strip comments first, as in the iOS guard above.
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
     * Returns the field declaration lines of a data class (name + type + default),
     * with whitespace collapsed.
     */
    private fun readConfigFields(file: File): List<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        return file.readLines()
            .map { it.trim() }
            .filter { it.startsWith("val ") }
            .map { it.removeSuffix(",").replace(Regex("\\s+"), " ") }
    }

    /**
     * Returns the `var` declarations from the body of one class. The file holds several
     * classes, so the body is located by brace balance to keep neighbours' fields out.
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
