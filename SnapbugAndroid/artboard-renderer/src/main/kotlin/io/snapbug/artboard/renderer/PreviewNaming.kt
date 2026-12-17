package io.snapbug.artboard.renderer

/** Экран или компонент, имя экрана и состояние — из имени функции превью и параметра `name` у `@Preview`. */
data class PreviewIdentity(
    val kind: Kind,
    /** null — превью компонента, ни к какому экрану не привязано. */
    val screen: String?,
    val state: String,
) {
    enum class Kind(val wire: String) { SCREEN("screen"), COMPONENT("component") }
}

/**
 * Слова, по которым превью считается экраном. Тот же набор, что у артборда abooka
 * (`inferKind` в artboard-codegen): галереи двух инструментов делят кадры одинаково.
 */
private val SCREEN_TOKENS = setOf("Screen", "Page", "Route", "Scaffold")

/**
 * `LoginScreenErrorPreview` → экран `LoginScreen`, состояние `Error`;
 * `LoginScreenPreview` + `@Preview(name = "Пусто")` → экран `LoginScreen`, состояние `Пусто`;
 * `AvatarPreview` → компонент, состояние `Avatar`.
 */
fun identifyPreview(functionName: String, previewName: String?): PreviewIdentity {
    val base = functionName.removeSuffix("Preview").removePrefix("Preview").ifEmpty { functionName }
    val words = splitCamel(base)
    val tokenAt = words.indexOfLast { it in SCREEN_TOKENS }
    val name = previewName?.trim()?.takeIf { it.isNotEmpty() }

    if (tokenAt >= 0) {
        val screen = words.subList(0, tokenAt + 1).joinToString("")
        val rest = words.subList(tokenAt + 1, words.size).joinToString("")
        return PreviewIdentity(PreviewIdentity.Kind.SCREEN, screen, name ?: rest.ifEmpty { "default" })
    }
    if (name != null && splitCamel(name.replace(Regex("[^A-Za-z]+"), " ")).any { word ->
            SCREEN_TOKENS.any { it.equals(word, ignoreCase = true) }
        }
    ) {
        return PreviewIdentity(PreviewIdentity.Kind.SCREEN, base, name)
    }
    return PreviewIdentity(PreviewIdentity.Kind.COMPONENT, null, name ?: base)
}

private fun splitCamel(raw: String): List<String> = raw
    .split(Regex("[^A-Za-z0-9]+"))
    .filter(String::isNotEmpty)
    .flatMap { token ->
        token.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1 $2")
            .split(' ')
    }
    .filter(String::isNotEmpty)
