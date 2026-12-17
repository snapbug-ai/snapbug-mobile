package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Privacy contract: a tap label is built from identifiers and roles; on-screen text is never
 * read on any of the three paths, since host screens may show names, phone numbers or amounts
 * that would end up in the bug report.
 *
 * The patterns target TYPES and MEMBERS that can carry on-screen text, not one spelling of one
 * variable: `(view as TextView).text`, `(target as? TextView)?.text`,
 * `is android.widget.TextView`, `.getText()` and a renamed receiver all carry the same risk.
 * False positives are cheaper than a real leak.
 */
class TapLabelPrivacyTest {

    private val forbidden = listOf(
        // Android View: any mention of TextView (qualified or not), any `.text` read
        // regardless of the receiver's name, any call to `getText()`.
        Regex("""\bTextView\b"""),
        Regex("""\.text\b"""),
        Regex("""\bgetText\s*\("""),
        // iOS UIKit. `accessibilityIdentifier` is the intended label source (an identifier,
        // not on-screen text), so it is allowed. `accessibilityLabel` is human-readable
        // text, banned just like `UILabel`/`titleLabel`.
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
                // Strip comments: mentioning a banned name in KDoc is not a violation.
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
     * Strips `//` and `/* */` comments with a char-by-char scanner rather than a regex: a naive
     * `//[^\n]*` would also cut at a `//` inside a string literal, so
     * `val url = BASE + "//" + view.text` would silently lose `view.text`. Literals are copied
     * as is.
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
