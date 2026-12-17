package io.snapbug.sdk.debugfeedback.internal

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `CValue.useContents { … }` places the struct into a `memScoped` arena that is freed the
 * moment the block returns, so letting the receiver escape (`useContents { this }`) leaves a
 * dangling pointer: every field read afterwards is undefined (e.g. `snapBubbleToEdge` reading
 * the frame off freed memory collapses the overlay window to 0×0).
 *
 * Kotlin/Native has no diagnostic for the escape, so this guards the source instead: read every
 * field inside the block, never hand the receiver out of it.
 */
class OverlayWindowNativeScopeTest {

    @Test
    fun `iOS sources never let a useContents receiver escape its scope`() {
        val iosSources = iosMainDir().walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(iosSources.isNotEmpty(), "no iosMain sources found — path guard is broken")

        val offenders = iosSources.flatMap { file ->
            file.readLines().withIndex()
                .filter { (_, line) -> ESCAPE.containsMatchIn(line) }
                .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
        }

        assertTrue(
            offenders.isEmpty(),
            "useContents receiver escapes its arena (reads after it are undefined):\n" +
                offenders.joinToString("\n"),
        )
    }

    private fun iosMainDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/iosMain/kotlin")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        fail("src/iosMain/kotlin not found from ${File("").absolutePath}")
    }

    private companion object {
        /** `useContents { this }` — the receiver itself handed out of the block. */
        val ESCAPE = Regex("""useContents\s*\{\s*this\s*\}""")
    }
}
