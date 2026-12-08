package io.snapbug.sdk.lite

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `snapbug-lite/.../SnapbugStart.kt` must expose the exact same public surface as
 * `snapbug-all-no-op/.../SnapbugStart.kt`: every `Snapbug.Companion` function, and every
 * top-level `class`/`enum class`/`object` (`OverlayMode`, `SnapbugStartConfig`, the stub
 * config classes, …). A consumer swaps `debugImplementation(snapbug)` for
 * `releaseImplementation(snapbug-lite)` and must not notice a missing declaration at
 * compile time — in the style of `snapbug-all`'s `ReportApiParityTest`.
 */
class LiteApiParityTest {

    @Test
    fun `lite SnapbugStart mirrors every public declaration of the no-op SnapbugStart`() {
        val root = findRepoDir()
        val liteFile = File(root, "snapbug-lite/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")
        val noOpFile = File(root, "snapbug-all-no-op/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt")

        val lite = declarations(liteFile)
        val noOp = declarations(noOpFile)

        assertTrue(lite.isNotEmpty(), "не удалось прочитать объявления lite SnapbugStart.kt")
        assertTrue("fun:start" in lite, "lite SnapbugStart.kt потерял Snapbug.Companion.start()")
        assertTrue("fun:report" in lite, "lite SnapbugStart.kt потерял Snapbug.Companion.report()")
        assertEquals(noOp, lite, "snapbug-lite разошёлся с snapbug-all-no-op по набору публичных объявлений")
    }

    @Test
    fun `lite DebugFeedbackNoOpConfig has the same vars as the no-op one`() {
        // sheetTheme (SNA-272) is the first var lite actually reads; the set must still match the
        // no-op twin line for line, or `debugFeedback { … }` stops compiling against one of them.
        val root = findRepoDir()
        val lite = classVars(File(root, "snapbug-lite/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"))
        val noOp = classVars(File(root, "snapbug-all-no-op/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"))
        assertTrue(noOp.any { it.startsWith("var sheetTheme:") }, "no-op DebugFeedbackNoOpConfig потерял sheetTheme")
        assertEquals(noOp, lite, "DebugFeedbackNoOpConfig в snapbug-lite разошёлся с snapbug-all-no-op")
    }

    /** `var` lines of `class DebugFeedbackNoOpConfig`'s body, whitespace collapsed. */
    private fun classVars(file: File): List<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        val text = file.readText()
        val start = text.indexOf("class DebugFeedbackNoOpConfig")
        if (start < 0) fail("нет class DebugFeedbackNoOpConfig в ${file.path}")
        val open = text.indexOf('{', start)
        var depth = 0
        var end = -1
        for (i in open until text.length) {
            if (text[i] == '{') depth++
            if (text[i] == '}' && --depth == 0) { end = i; break }
        }
        if (end < 0) fail("не нашёл конец class DebugFeedbackNoOpConfig в ${file.path}")
        return text.substring(open + 1, end).lines().map { it.trim() }
            .filter { it.startsWith("var ") }
            .map { it.replace(Regex("\\s+"), " ") }
    }

    /** `fun:<name>` for `Snapbug.Companion` functions, `type:<name>` for top-level class/enum class/object. */
    private fun declarations(file: File): Set<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        val functionRegex = Regex("""^fun Snapbug\.Companion\.(\w+)\(.*""")
        val typeRegex = Regex("""^(?:\w+\s+)*?(class|enum class|object)\s+(\w+).*""")
        val result = mutableSetOf<String>()
        for (rawLine in file.readLines()) {
            if (rawLine.startsWith(" ") || rawLine.startsWith("\t")) continue // only top-level lines
            functionRegex.find(rawLine)?.let { result += "fun:${it.groupValues[1]}" }
            typeRegex.find(rawLine)?.let { result += "type:${it.groupValues[2]}" }
        }
        return result
    }

    /** Поднимается от рабочей директории теста до каталога SnapbugAndroid. */
    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug-lite").isDirectory &&
                File(dir, "snapbug-all-no-op").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
