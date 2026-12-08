package io.snapbug.sdk.debugfeedback.internal

import java.io.File
import java.lang.reflect.Modifier
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SNA-78: a Russian device showed the whole overlay (bubble menu, Connect dialog, report
 * screen) in English. The strings were translated all along — the Android actual decided
 * the language from `Locale.getDefault()`, which the framework narrows to a language the
 * APK has Android resources for, falling back to English.
 */
class OverlayLocaleTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun `Russian device speaks Russian even when the process default fell back to English`() {
        // [ru, en] device, host app without res/values-ru: the framework sets en as default.
        assertTrue(overlaySpeaksRussian(processDefault = Locale.ENGLISH, userPreferred = Locale("ru", "RU")))
    }

    @Test
    fun `app that explicitly chose Russian keeps it`() {
        assertTrue(overlaySpeaksRussian(processDefault = Locale("ru"), userPreferred = Locale.US))
    }

    @Test
    fun `English device stays English`() {
        assertFalse(overlaySpeaksRussian(processDefault = Locale.US, userPreferred = Locale.US))
        // Pre-N (no LocaleList) / stubbed host: only the process default counts.
        assertFalse(overlaySpeaksRussian(processDefault = Locale.US, userPreferred = null))
    }

    @Test
    fun `android actual consults the user's language list, not only Locale getDefault`() {
        val source = File(findModuleDir(), "src/androidMain/kotlin/io/snapbug/sdk/debugfeedback/internal/Strings.android.kt")
            .readText()
        assertTrue(
            "LocaleList.getDefault()" in source,
            "Strings.android.kt снова решает язык только по Locale.getDefault() — " +
                "на русском устройстве без res/values-ru у приложения оверлей станет английским (SNA-78)",
        )
    }

    /**
     * Every overlay string must actually have a Russian column. Walks all `String` getters of
     * [Strings] reflectively, so a newly added `localized("X", "X")` (or a pasted English
     * second argument) turns red without anyone remembering to list it in a test.
     */
    @Test
    fun `every Strings entry has a distinct Cyrillic translation`() {
        val getters = Strings::class.java.declaredMethods.filter {
            it.name.startsWith("get") && it.parameterCount == 0 &&
                it.returnType == String::class.java && Modifier.isPublic(it.modifiers)
        }
        assertTrue(getters.size > 100, "нашлось подозрительно мало строк: ${getters.size}")

        fun read(russian: Boolean) = run {
            Strings.forceRussianForTests = russian
            getters.associate { it.name to it.invoke(Strings) as String }
        }
        val en = read(russian = false)
        val ru = read(russian = true)

        // Product/technical names that are legitimately identical in both locales.
        val sameInBothLocales = setOf("getCategoryPrefs", "getConnectGetUrl")
        val untranslated = getters.map { it.name }
            .filter { it !in sameInBothLocales }
            .filter { en[it] == ru[it] || ru[it]!!.none { ch -> ch in 'А'..'я' || ch == 'ё' || ch == 'Ё' } }
        assertEquals(emptyList(), untranslated, "строки без русского перевода")
    }

    /**
     * The overlay's visible text must come from [Strings]. A string literal handed straight to
     * Compose `Text(...)` or a `contentDescription` is English on every device.
     */
    @Test
    fun `android overlay UI has no hardcoded English text`() {
        val uiLiteral = Regex("""(?:\bText\(\s*|contentDescription\s*=\s*|\btext\s*=\s*)"[A-Za-z]""")
        val offenders = File(findModuleDir(), "src/androidMain/kotlin/io/snapbug/sdk/debugfeedback").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    if (uiLiteral.containsMatchIn(line) && !line.trimStart().startsWith("//")) {
                        "${file.name}:${i + 1}: ${line.trim()}"
                    } else {
                        null
                    }
                }
            }
            .toList()
        assertEquals(emptyList(), offenders, "захардкоженный английский текст в UI оверлея")
    }

    private fun findModuleDir(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "src/androidMain/kotlin/io/snapbug/sdk/debugfeedback").isDirectory) return dir
            val nested = File(dir, "snapbug")
            if (File(nested, "src/androidMain/kotlin/io/snapbug/sdk/debugfeedback").isDirectory) return nested
            dir = dir.parentFile
        }
        error("snapbug module dir not found from ${System.getProperty("user.dir")}")
    }
}
