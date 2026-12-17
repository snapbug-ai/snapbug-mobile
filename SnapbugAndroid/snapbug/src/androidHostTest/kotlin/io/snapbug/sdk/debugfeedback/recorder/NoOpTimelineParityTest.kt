package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * The public API of the live module and the no-op must match: the consumer swaps the
 * `debugImplementation`/`releaseImplementation` artifact and does not touch code.
 * A drifted twin breaks ONLY the release build, i.e. on the consumer's side,
 * not ours.
 *
 * This is a SOURCE TEXT CHECK, not a compiled ABI check. It reads the
 * declaration of each function from BOTH modules, collapses whitespace and compares
 * them whole: name, receiver, every parameter (name, type, default) and return
 * type, plus whether `@Composable` sits right above the declaration. It does not run
 * the compiler, so differently formatted but equivalent declarations could in theory
 * drift unnoticed.
 *
 * Expected signatures are NOT hardcoded here as a second copy: they are read from the
 * LIVE module. That way the test does not go stale when the live API changes legitimately: it
 * starts failing only if someone FORGOT to update the no-op afterwards. If the signature
 * cannot be extracted from the live module (zero matches), the test fails
 * loudly instead of passing vacuously.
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

    /** Normalized declaration text plus whether `@Composable` is above it. */
    private data class Signature(val declaration: String, val isComposable: Boolean)

    private fun readSources(dir: File): String =
        dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }

    /**
     * Extracts the signature of function [functionName] from source text: from
     * visibility modifiers and `fun` (including the receiver, if any) through
     * the parameter list, with brackets, accounting for nested ones (e.g. a lambda-typed
     * parameter `@Composable () -> Unit`), and the return type, if any, up to
     * the body's `{`/`=`. Whitespace is collapsed to one space. `@Composable` above the declaration
     * is detected by a separate backward pass over lines: only blank
     * lines, KDoc and other annotations are skipped; the first "real" line of code
     * stops the pass, so the PREVIOUS function's annotation does not leak in.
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
