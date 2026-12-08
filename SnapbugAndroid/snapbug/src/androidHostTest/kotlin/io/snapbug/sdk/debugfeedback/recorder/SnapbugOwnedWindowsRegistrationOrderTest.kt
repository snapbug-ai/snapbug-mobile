package io.snapbug.sdk.debugfeedback.recorder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Инвариант: КАЖДЫЙ `makeKeyAndVisible()` в `iosMain` обязан идти ПОСЛЕ
 * `SnapbugOwnedWindows.register(...)` для того же окна, а не до.
 *
 * `UIWindowDidBecomeKeyNotification` доставляется СИНХРОННО, инлайн внутри
 * самого `makeKeyAndVisible()` (подтверждено на симуляторе отдельным
 * минимальным UIKit-приложением) — значит `UiKitTapCapture` увидит окно в
 * реестре [SnapbugOwnedWindows] только если регистрация случилась СТРОГО ДО
 * вызова. Один statement не по ту сторону — и окно Snapbug на секунду
 * становится «окном хоста» с точки зрения перехвата: тапы во время
 * аннотирования (набор описания, нажатие Send) улетают в баг-репорт, а
 * `dismiss*()` ни разу не возвращает `keyWindow` хосту, так что перехват
 * дальше не восстанавливается до конца процесса.
 *
 * Этот класс регрессии уже произошёл дважды подряд в одной и той же задаче
 * (`register` стоял ПОСЛЕ `makeKeyAndVisible()` на 6 из 9 сайтов) — обычный
 * ревью на глаз пропускает такое, потому что обе строки рядом и выглядят
 * взаимозаменяемо. Приём тот же, что у `IosTimelineWiringTest` и
 * `OverlayWindowNativeScopeTest`: сторож на исходники, а не тест поведения,
 * которое неоткуда пощупать без симулятора.
 *
 * Ресивер разбирается в ЛЮБОЙ форме: `window.makeKeyAndVisible()`,
 * `window?.makeKeyAndVisible()`, `requireWindow().makeKeyAndVisible()`,
 * `checkNotNull(w).makeKeyAndVisible()`. Ранняя версия сторожа требовала
 * `\w` прямо перед точкой и поэтому НЕ ВИДЕЛА безопасный вызов `?.` — самую
 * идиоматичную здесь форму, ведь все окна лежат в nullable-полях
 * (`annotationWindow?.setHidden(true)` рядом в тех же функциях). Достаточно
 * было переписать один сайт на `?.` и удалить его `register`, чтобы сторож
 * отрапортовал «0 нарушителей» на заведомо сломанном коде.
 *
 * Сравнение ресивера с аргументом `register(...)` идёт по ПОСЛЕДНЕМУ
 * идентификатору выражения — так `register(w)` засчитывается для
 * `checkNotNull(w).makeKeyAndVisible()`, но `register(bubbleWindow)` НЕ
 * засчитывается для `annotationWindow.makeKeyAndVisible()` (проверка
 * остаётся адресной, а не «где-то рядом был какой-нибудь register»).
 *
 * Сканирование идёт по исходнику с ВЫРЕЗАННЫМИ комментариями и ЗАТЁРТЫМ
 * содержимым строковых/char-литералов (см. [stripCommentsPreservingLines]) —
 * иначе KDoc, объясняющий этот же инвариант прозой (как этот файл, как сам
 * [UiKitTapCapture]), сам бы себя триггерил, а лог вида
 * `logWarning("…", "… call window.makeKeyAndVisible() last")` давал бы
 * фантомного нарушителя. Количество строк не меняется, чтобы репортинг
 * file:line остался точным.
 *
 * Чего сторож НЕ проверяет сознательно: `setHidden(false)` и
 * `makeKeyWindow()`. Их ресивер сплошь и рядом регистрируется в ДРУГОЙ
 * функции (`overlayWindow` — в `attach()`, а показывают его обратно все
 * `dismiss*()`), так что такая проверка была бы стабильно ложноположительной
 * и её бы ослабили первым же коммитом. Инвариант «зарегистрировать раньше,
 * чем окно вообще может стать видимым» держится в коде тем, что `register`
 * стоит сразу за конструктором `UIWindow(...)`, до всякой настройки.
 */
class SnapbugOwnedWindowsRegistrationOrderTest {

    /** Вызов `makeKeyAndVisible()` с ресивером — любым выражением перед точкой. */
    private val callPattern = Regex("""\??\.\s*makeKeyAndVisible\s*\(\s*\)""")

    /** Тот же вызов без ресивера вообще (голым, внутри `apply { … }`). */
    private val bareCallPattern = Regex("""(?<![.\w])makeKeyAndVisible\s*\(\s*\)""")

    /** Последний идентификатор выражения: `checkNotNull(w)` → `w`, `win?` → `win`. */
    private val trailingIdentifierPattern = Regex("""([A-Za-z_]\w*)[^A-Za-z0-9_]*$""")

    /** Заголовок функции — граница, до которой ищем парный `register(...)`. */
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
     * Голый `makeKeyAndVisible()` без ресивера (внутри `apply { … }`) сторож
     * выше не разбирает вообще — он не может понять, какое окно стало
     * ключевым, и молча пропустил бы такой сайт мимо всех проверок. Эта
     * задача сознательно вынесла все такие сайты наружу именно поэтому;
     * если кто-то вернёт голую форму, пусть тест провалится явно, а не
     * притворяется, что всё проверено.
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

    /** Индекс первой строки тела объемлющей функции (или 0, если заголовок не найден). */
    private fun enclosingFunctionStart(lines: List<String>, index: Int): Int {
        for (i in index - 1 downTo 0) {
            if (funHeaderPattern.containsMatchIn(lines[i])) return i
        }
        return 0
    }

    private fun trailingIdentifierOf(expression: String): String? =
        trailingIdentifierPattern.find(expression.trim())?.groupValues?.get(1)

    /**
     * Имена окон, переданных в `SnapbugOwnedWindows.register(...)` на этой
     * строке. Аргумент вычитывается по балансу скобок (а не регэкспом), чтобы
     * `register(checkNotNull(w))` разбирался так же, как `register(w)`.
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
     * Построчный вырезатель `//`- и `/* */`-комментариев, ЗАТИРАЮЩИЙ ПРОБЕЛАМИ
     * и содержимое строковых/char-литералов (кавычки остаются на месте).
     * Количество строк и длина каждой строки сохраняются 1:1 с оригиналом —
     * этому сторожу, в отличие от `TapLabelPrivacyTest.stripComments`, нужны
     * точные индексы строк для репортинга file:line.
     *
     * Затирать содержимое литералов обязательно: без этого лог вида
     * `logWarning("OverlayWindow", "remember to call window.makeKeyAndVisible() last")`
     * даёт нарушителя на ровном месте, а сторож, падающий на тексте сообщения,
     * будет «починен» ослаблением.
     *
     * Не претендует на полный Kotlin-парсер (тройные кавычки, вложенные block
     * comments не поддержаны) — этого достаточно для реальных исходников
     * `iosMain`, где `makeKeyAndVisible()` не встречается внутри raw string.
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
