package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Invariant: EVERY `makeKeyAndVisible()` in `iosMain` must come AFTER
 * `SnapbugOwnedWindows.register(...)` for the same window, not before.
 *
 * `UIWindowDidBecomeKeyNotification` is delivered SYNCHRONOUSLY, inline inside
 * `makeKeyAndVisible()` itself (confirmed on the simulator with a separate
 * minimal UIKit app), so `UiKitTapCapture` sees the window in the
 * [SnapbugOwnedWindows] registry only if registration happened STRICTLY BEFORE
 * the call. One statement on the wrong side and the Snapbug window briefly
 * becomes a "host window" as far as capture is concerned: taps made while
 * annotating (typing the description, pressing Send) leak into the bug report, and
 * `dismiss*()` never hands `keyWindow` back to the host, so capture
 * does not recover until the process ends.
 *
 * Both lines sit next to each other and look interchangeable, so review misses it. Same
 * technique as `IosTimelineWiringTest` and `OverlayWindowNativeScopeTest`: a guard over the
 * sources rather than a behavior test, which would need a simulator.
 *
 * The receiver is parsed in ANY form: `window.makeKeyAndVisible()`,
 * `window?.makeKeyAndVisible()`, `requireWindow().makeKeyAndVisible()`,
 * `checkNotNull(w).makeKeyAndVisible()`. The safe call `?.` is the most idiomatic form here,
 * since all windows live in nullable fields.
 *
 * The receiver is matched against the `register(...)` argument by the LAST
 * identifier of the expression, so `register(w)` counts for
 * `checkNotNull(w).makeKeyAndVisible()`, but `register(bubbleWindow)` does NOT
 * count for `annotationWindow.makeKeyAndVisible()` (the check
 * stays targeted, not "some register was somewhere nearby").
 *
 * Scanning runs over the source with comments STRIPPED and the contents of
 * string/char literals BLANKED (see [stripCommentsPreservingLines]);
 * otherwise a KDoc explaining this same invariant in prose (like this file, like
 * [UiKitTapCapture] itself) would trigger itself, and a log like
 * `logWarning("…", "… call window.makeKeyAndVisible() last")` would produce
 * a phantom violation. The line count does not change, so file:line
 * reporting stays accurate.
 *
 * What the guard deliberately does NOT check: `setHidden(false)` and
 * `makeKeyWindow()`. Their receiver is routinely registered in a DIFFERENT
 * function (`overlayWindow` in `attach()`, while every `dismiss*()` shows it
 * again), so such a check would be consistently false-positive
 * and would get weakened in the very first commit. The invariant "register before
 * the window can become visible at all" is held in code by `register`
 * sitting right after the `UIWindow(...)` constructor, before any setup.
 */
class SnapbugOwnedWindowsRegistrationOrderTest {

    /** A `makeKeyAndVisible()` call with a receiver: any expression before the dot. */
    private val callPattern = Regex("""\??\.\s*makeKeyAndVisible\s*\(\s*\)""")

    /** The same call with no receiver at all (bare, inside `apply { … }`). */
    private val bareCallPattern = Regex("""(?<![.\w])makeKeyAndVisible\s*\(\s*\)""")

    /** Last identifier of an expression: `checkNotNull(w)` → `w`, `win?` → `win`. */
    private val trailingIdentifierPattern = Regex("""([A-Za-z_]\w*)[^A-Za-z0-9_]*$""")

    /** Function header: the boundary up to which we look for the matching `register(...)`. */
    private val funHeaderPattern = Regex("""^\s*(?:[\w@]+\s+)*fun\b""")

    private val registerMarker = "SnapbugOwnedWindows.register("

    @Test
    fun `every makeKeyAndVisible is preceded by a register for the same window`() {
        val iosMain = findIosMainDir()
        var callSitesChecked = 0
        val offenders = mutableListOf<String>()

        iosMain.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val lines = stripCommentsPreservingLines(file.readLines())
            lines.forEachIndexed { index, line ->
                callPattern.findAll(line).forEach { match ->
                    callSitesChecked++
                    val where = "${file.relativeTo(iosMain).path}:${index + 1}"
                    val receiver = trailingIdentifierOf(line.substring(0, match.range.first))
                    if (receiver == null) {
                        offenders += "$where: makeKeyAndVisible() on an unrecognisable receiver — " +
                            "the guard cannot tell which window becomes key here"
                        return@forEach
                    }
                    val from = enclosingFunctionStart(lines, index)
                    val seenAbove = (from until index).any { receiver in registeredNamesIn(lines[it]) }
                    if (!seenAbove) {
                        offenders += "$where: makeKeyAndVisible() on `$receiver` with no " +
                            "SnapbugOwnedWindows.register($receiver) above it in the enclosing function " +
                            "(scanned lines ${from + 1}..$index)"
                    }
                }
            }
        }

        assertTrue(
            callSitesChecked > 0,
            "no makeKeyAndVisible() call sites found — path resolution broke, or every site now uses the bare apply-block form this test cannot see",
        )
        assertTrue(offenders.isEmpty(), offenders.joinToString("\n"))
    }

    /**
     * A bare `makeKeyAndVisible()` with no receiver (inside `apply { … }`) is not
     * parsed by the guard above at all: it cannot tell which window became
     * key, and would silently let such a site slip past every check. This
     * is why no such sites exist; if the bare form comes back, the test fails explicitly rather than
     * pretending everything was checked.
     */
    @Test
    fun `no makeKeyAndVisible call site hides its receiver inside an apply block`() {
        val iosMain = findIosMainDir()
        val offenders = iosMain.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                val original = file.readLines()
                val stripped = stripCommentsPreservingLines(original)
                stripped.withIndex()
                    .filter { (_, line) -> bareCallPattern.containsMatchIn(line) }
                    .map { (index, _) -> "${file.relativeTo(iosMain).path}:${index + 1}: ${original[index].trim()}" }
            }
            .toList()

        assertTrue(offenders.isEmpty(), "bare makeKeyAndVisible() with no explicit receiver:\n${offenders.joinToString("\n")}")
    }

    /** Index of the first body line of the enclosing function (or 0 if no header is found). */
    private fun enclosingFunctionStart(lines: List<String>, index: Int): Int {
        for (i in index - 1 downTo 0) {
            if (funHeaderPattern.containsMatchIn(lines[i])) return i
        }
        return 0
    }

    private fun trailingIdentifierOf(expression: String): String? =
        trailingIdentifierPattern.find(expression.trim())?.groupValues?.get(1)

    /**
     * Names of windows passed to `SnapbugOwnedWindows.register(...)` on this
     * line. The argument is read by bracket balance (not a regex), so that
     * `register(checkNotNull(w))` parses the same as `register(w)`.
     */
    private fun registeredNamesIn(line: String): List<String> {
        val names = mutableListOf<String>()
        var from = 0
        while (true) {
            val start = line.indexOf(registerMarker, from)
            if (start < 0) return names
            var i = start + registerMarker.length
            var depth = 1
            val argument = StringBuilder()
            while (i < line.length) {
                val c = line[i]
                if (c == '(') depth++
                if (c == ')') {
                    depth--
                    if (depth == 0) break
                }
                argument.append(c)
                i++
            }
            trailingIdentifierOf(argument.toString())?.let { names += it }
            from = start + registerMarker.length
        }
    }

    /**
     * Line-by-line stripper of `//` and `/* */` comments that also BLANKS WITH SPACES
     * the contents of string/char literals (the quotes stay in place).
     * Line count and the length of every line are kept 1:1 with the original:
     * unlike `TapLabelPrivacyTest.stripComments`, this guard needs
     * exact line indices for file:line reporting.
     *
     * Blanking literal contents is mandatory: without it a log like
     * `logWarning("OverlayWindow", "remember to call window.makeKeyAndVisible() last")`
     * produces a violation out of nowhere, and a guard that fails on message text
     * will get "fixed" by weakening it.
     *
     * Does not pretend to be a full Kotlin parser (triple quotes, nested block
     * comments are not supported); this is enough for the real `iosMain`
     * sources, where `makeKeyAndVisible()` never appears inside a raw string.
     */
    private fun stripCommentsPreservingLines(lines: List<String>): List<String> {
        val result = ArrayList<String>(lines.size)
        var inBlockComment = false
        for (line in lines) {
            val sb = StringBuilder(line.length)
            var i = 0
            var inString = false
            var inChar = false
            val n = line.length
            while (i < n) {
                if (inBlockComment) {
                    if (i + 1 < n && line[i] == '*' && line[i + 1] == '/') {
                        inBlockComment = false
                        sb.append("  ")
                        i += 2
                    } else {
                        sb.append(' ')
                        i++
                    }
                    continue
                }
                val c = line[i]
                when {
                    inString -> {
                        if (c == '\\' && i + 1 < n) {
                            sb.append("  ")
                            i += 2
                        } else {
                            sb.append(if (c == '"') c else ' ')
                            i++
                            if (c == '"') inString = false
                        }
                    }
                    inChar -> {
                        if (c == '\\' && i + 1 < n) {
                            sb.append("  ")
                            i += 2
                        } else {
                            sb.append(if (c == '\'') c else ' ')
                            i++
                            if (c == '\'') inChar = false
                        }
                    }
                    c == '"' -> {
                        inString = true
                        sb.append(c)
                        i++
                    }
                    c == '\'' -> {
                        inChar = true
                        sb.append(c)
                        i++
                    }
                    c == '/' && i + 1 < n && line[i + 1] == '*' -> {
                        inBlockComment = true
                        sb.append("  ")
                        i += 2
                    }
                    c == '/' && i + 1 < n && line[i + 1] == '/' -> {
                        i = n
                    }
                    else -> {
                        sb.append(c)
                        i++
                    }
                }
            }
            result += sb.toString()
        }
        return result
    }

    private fun findIosMainDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "snapbug/src/iosMain/kotlin")
            if (candidate.isDirectory) return candidate
            val local = File(dir, "src/iosMain/kotlin")
            if (local.isDirectory) return local
            dir = dir.parentFile
        }
        fail("iosMain sources not found from ${File("").absolutePath}")
    }
}
