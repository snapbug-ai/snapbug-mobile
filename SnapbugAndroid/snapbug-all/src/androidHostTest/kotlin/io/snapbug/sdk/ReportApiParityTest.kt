package io.snapbug.sdk

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `Snapbug.Companion` extension functions declared in the real `snapbug-all` module
 * (`start`, `report`, …) and its `snapbug-all-no-op` twin must expose the identical set
 * of entry points — a consumer swaps `debugImplementation`/`releaseImplementation` and
 * must not notice a missing function at compile time.
 *
 * Source-text check, in the style of `debug-feedback`'s `ConfigNoOpParityTest`: there is
 * no behavioural host test wired for `Snapbug.start()`/`report()` here (no fake Activity),
 * so this pins the *declared* function names instead.
 */
class ReportApiParityTest {

    @Test
    fun `no-op SnapbugStart mirrors every Snapbug Companion function of the live one, including report`() {
        val root = findRepoDir()
        val live = companionFunctionNames(
            File(root, "snapbug-all/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"),
        )
        val noOp = companionFunctionNames(
            File(root, "snapbug-all-no-op/src/androidMain/kotlin/io/snapbug/sdk/SnapbugStart.kt"),
        )

        assertTrue(live.isNotEmpty(), "не удалось прочитать Snapbug.Companion функции живого SnapbugStart.kt")
        assertTrue("report" in live, "живой SnapbugStart.kt потерял Snapbug.Companion.report()")
        assertEquals(live, noOp, "no-op SnapbugStart разошёлся с живым по набору Snapbug.Companion функций")
    }

    /** Имена функций из строк вида `fun Snapbug.Companion.<name>(...`. */
    private fun companionFunctionNames(file: File): Set<String> {
        if (!file.isFile) fail("нет файла: ${file.path}")
        val regex = Regex("""^fun Snapbug\.Companion\.(\w+)\(.*""")
        return file.readLines()
            .mapNotNull { regex.find(it.trim())?.groupValues?.get(1) }
            .toSet()
    }

    /** Поднимается от рабочей директории теста до каталога SnapbugAndroid. */
    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug-all").isDirectory &&
                File(dir, "snapbug-all-no-op").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
