package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Публичный API живого модуля и no-op обязаны совпадать: потребитель меняет
 * артефакт `debugImplementation`/`releaseImplementation` и не трогает код.
 * Рассинхрон двойника ломает ТОЛЬКО release-сборку — то есть у потребителя,
 * а не у нас.
 *
 * Это ПРОВЕРКА ИСХОДНОГО ТЕКСТА, а не скомпилированного ABI. Она читает
 * объявление каждой функции из ОБОИХ модулей, схлопывает пробелы и сравнивает
 * их целиком — имя, receiver, каждый параметр (имя, тип, дефолт) и тип
 * возврата, плюс отдельно наличие `@Composable` прямо над объявлением. Она
 * не гоняет компилятор и ничего не знает о семантически идентичных, но
 * по-разному написанных объявлениях за пределами схлопывания пробелов (иначе
 * говоря — ложноотрицательный дрейф теоретически возможен на экзотическом
 * форматировании, которого сейчас в этих файлах нет).
 *
 * Ожидаемые сигнатуры НЕ хардкодятся здесь второй копией — они читаются из
 * ЖИВОГО модуля. Так тест не стареет, когда живой API меняется легитимно: он
 * начинает падать, только если no-op ЗАБЫЛИ обновить следом. Если извлечь
 * сигнатуру из живого модуля не удалось (ноль совпадений), тест падает
 * громко, а не проходит вхолостую.
 */
class NoOpTimelineParityTest {

    private val functionNames = listOf("snapbugTap", "SnapbugTimelineRoot")

    @Test
    fun `no-op mirrors every public timeline signature exactly`() {
        val root = findRepoDir()
        val liveSource = readSources(File(root, "snapbug/src/mobileMain/kotlin"))
        val noOpSource = readSources(File(root, "snapbug-no-op/src/commonMain/kotlin"))

        functionNames.forEach { name ->
            val live = extractSignature(liveSource, name)
                ?: fail(
                    "Could not locate 'fun $name(' in the LIVE module's commonMain sources — " +
                        "derivation found zero signatures, refusing to pass vacuously.",
                )
            val noOp = extractSignature(noOpSource, name)
                ?: fail(
                    "snapbug-no-op is missing a '$name' declaration entirely " +
                        "(no 'fun $name(' found in its commonMain sources).",
                )

            assertEquals(
                live,
                noOp,
                "no-op signature for '$name' has drifted from the live module.\n" +
                    "  live:  ${live.declaration}  (@Composable=${live.isComposable})\n" +
                    "  no-op: ${noOp.declaration}  (@Composable=${noOp.isComposable})",
            )
        }
    }

    /** Нормализованный текст объявления плюс наличие `@Composable` над ним. */
    private data class Signature(val declaration: String, val isComposable: Boolean)

    private fun readSources(dir: File): String =
        dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }

    /**
     * Извлекает сигнатуру функции [functionName] из исходного текста: от
     * модификаторов видимости и `fun` (включая receiver, если есть) через
     * список параметров — со скобками, учитывая вложенные (например, лямбда-тип
     * параметра `@Composable () -> Unit`) — и, если есть, тип возврата, до
     * `{`/`=` тела. Пробелы схлопываются в один. `@Composable` над объявлением
     * определяется отдельным проходом строк назад: пропускаются только пустые
     * строки, KDoc и другие аннотации, первая «настоящая» строка кода
     * останавливает проход — так аннотация ПРЕДЫДУЩЕЙ функции не подмешивается.
     */
    private fun extractSignature(source: String, functionName: String): Signature? {
        val funRegex = Regex(
            """(?:(?:public|internal|private|protected)\s+)*fun\s+(?:[A-Za-z_][\w.]*\.)?""" +
                Regex.escape(functionName) + """\s*\(""",
        )
        val match = funRegex.find(source) ?: return null
        val declarationStart = match.range.first
        val openParenIndex = match.range.last

        var depth = 0
        var closeParenIndex = -1
        var i = openParenIndex
        while (i < source.length) {
            when (source[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) {
                        closeParenIndex = i
                        break
                    }
                }
            }
            i++
        }
        if (closeParenIndex == -1) return null

        val afterParen = source.substring(closeParenIndex + 1)
        val returnTypeMatch = Regex("""^\s*:\s*[^{=\n]+""").find(afterParen)
        val declarationEnd = if (returnTypeMatch != null) {
            closeParenIndex + 1 + returnTypeMatch.range.last + 1
        } else {
            closeParenIndex + 1
        }

        val declarationRaw = source.substring(declarationStart, declarationEnd)
        val normalized = declarationRaw.replace(Regex("""\s+"""), " ").trim()
        val isComposable = hasComposableAnnotationAbove(source, declarationStart)
        return Signature(declaration = normalized, isComposable = isComposable)
    }

    private fun hasComposableAnnotationAbove(source: String, declarationStart: Int): Boolean {
        val lines = source.substring(0, declarationStart).lines()
        var idx = lines.size - 1
        while (idx >= 0) {
            val line = lines[idx].trim()
            when {
                line.isEmpty() -> idx--
                line.startsWith("@") -> {
                    if (line.startsWith("@Composable")) return true
                    idx--
                }
                line.startsWith("/**") || line.startsWith("*") || line.endsWith("*/") -> idx--
                else -> return false
            }
        }
        return false
    }

    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug-no-op/build.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        fail("SnapbugAndroid root not found from ${File("").absolutePath}")
    }
}
