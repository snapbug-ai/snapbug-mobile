package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Контракт приватности из спеки: подпись тапа собирается из идентификаторов и
 * ролей, текст с экрана не читается ни на одном из трёх путей. На экранах
 * initech — имена клиентов, телефоны и зарплаты; один `view.text` в резолвере
 * отправляет их в багрепорт.
 *
 * Паттерны намеренно бьют по ТИПАМ и ЧЛЕНАМ, которые способны нести текст с
 * экрана, а не по одному написанию одной переменной: `view.text` — лишь один
 * из множества эквивалентных способов прочитать `TextView.text`
 * (`(view as TextView).text`, `(target as? TextView)?.text`,
 * `is android.widget.TextView`, `.getText()`, переименованный receiver —
 * все они несут один и тот же риск). Ложные срабатывания здесь дешевле одной
 * реальной утечки телефона или зарплаты в баг-трекер.
 */
class TapLabelPrivacyTest {

    private val forbidden = listOf(
        // Android View: любое упоминание TextView (квалифицированное или нет),
        // любое чтение `.text` независимо от имени receiver'а, любой вызов
        // `getText()`. Раньше запрет ловил только `view.text` и `is TextView` —
        // этого не хватало против `(view as TextView).text`,
        // `(target as? TextView)?.text`, `is android.widget.TextView` и
        // переименованного receiver'а.
        Regex("""\bTextView\b"""),
        Regex("""\.text\b"""),
        Regex("""\bgetText\s*\("""),
        // iOS UIKit. `accessibilityIdentifier` — разрешённый и фактически
        // ЦЕЛЕВОЙ источник подписи (это идентификатор, не текст с экрана) —
        // паттерн его НЕ трогает. `accessibilityLabel` — человекочитаемый
        // текст, запрещён наравне с `UILabel`/`titleLabel`.
        Regex("""\bUILabel\b"""),
        Regex("""\btitleLabel\b"""),
        Regex("""\baccessibilityLabel\b"""),
        Regex("""\.text\b\s*\?\.\s*toString"""),
        // Compose semantics
        Regex("""SemanticsProperties\.(Text|EditableText)"""),
    )

    private val scanned = listOf(
        "androidMain/kotlin/io/snapbug/sdk/debugfeedback/recorder",
        "commonMain/kotlin/io/snapbug/sdk/debugfeedback/recorder",
        "iosMain/kotlin/io/snapbug/sdk/debugfeedback/recorder",
    )

    @Test
    fun `no tap label path reads text off the screen`() {
        val src = findSrcDir()
        var filesChecked = 0
        scanned.forEach { relative ->
            val dir = File(src, relative)
            if (!dir.isDirectory) return@forEach
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                filesChecked++
                // Комментарии вырезаем: запреты положено обсуждать в KDoc, и
                // слово «UILabel» в объяснении, почему его тут нет, — не нарушение.
                val body = stripComments(file.readText())
                forbidden.forEach { pattern ->
                    val hit = pattern.find(body)
                    if (hit != null) {
                        fail("${file.relativeTo(src)} reads on-screen text: '${hit.value}'")
                    }
                }
            }
        }
        assertTrue(filesChecked > 0, "no recorder sources scanned — path resolution broke")
    }

    /**
     * Вырезает `//`- и `/* */`-комментарии посимвольным сканером, а не
     * регэкспом по всему файлу: наивный `//[^\n]*` стирает всё до конца
     * строки от ПЕРВОГО `//`, даже если он лежит внутри строкового литерала —
     * `val url = BASE + "//" + view.text` терял бы `view.text` молча.
     * Литералы (`"..."`, `"""..."""`, `'x'`) копируются как есть, `//`/`/* */`
     * внутри них не считаются началом комментария.
     */
    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            val c = source[i]
            when {
                // Triple-quoted string — content copied verbatim, no escapes.
                c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"' -> {
                    out.append("\"\"\"")
                    i += 3
                    fun atClosingTripleQuote() =
                        i + 2 < n && source[i] == '"' && source[i + 1] == '"' && source[i + 2] == '"'
                    while (i < n && !atClosingTripleQuote()) {
                        out.append(source[i])
                        i++
                    }
                    val end = minOf(i + 3, n)
                    out.append(source, i, end)
                    i = end
                }
                // Regular string literal, backslash-escape aware.
                c == '"' -> {
                    out.append(c)
                    i++
                    while (i < n && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < n) {
                            out.append(source[i]).append(source[i + 1])
                            i += 2
                        } else {
                            out.append(source[i])
                            i++
                        }
                    }
                    if (i < n) {
                        out.append(source[i])
                        i++
                    }
                }
                // Char literal, backslash-escape aware.
                c == '\'' -> {
                    out.append(c)
                    i++
                    while (i < n && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < n) {
                            out.append(source[i]).append(source[i + 1])
                            i += 2
                        } else {
                            out.append(source[i])
                            i++
                        }
                    }
                    if (i < n) {
                        out.append(source[i])
                        i++
                    }
                }
                // Block comment — dropped entirely (not copied).
                c == '/' && i + 1 < n && source[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < n && !(source[i] == '*' && source[i + 1] == '/')) i++
                    i = minOf(i + 2, n)
                }
                // Line comment — dropped to end of line.
                c == '/' && i + 1 < n && source[i + 1] == '/' -> {
                    while (i < n && source[i] != '\n') i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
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
