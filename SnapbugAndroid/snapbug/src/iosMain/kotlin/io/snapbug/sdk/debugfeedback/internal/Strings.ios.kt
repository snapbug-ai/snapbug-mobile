package io.snapbug.sdk.debugfeedback.internal

import platform.Foundation.NSBundle
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

/**
 * `NSLocale.currentLocale.languageCode` is the *region format* language, not the app's:
 * a device formatting dates as en_GB while running a Russian app reported "en" and the
 * overlay came up English inside a Russian UI.
 *
 * The bundle's resolved localization is authoritative *only* when the app actually ships
 * Russian — otherwise it always reports the development language ("en") even on a fully
 * Russian device, which is how a Russian app (whose strings are hardcoded, not localized)
 * ended up with an English overlay. In that case fall back to the device's own language.
 */
internal actual val isRussianLocale: Boolean by lazy {
    val bundle = NSBundle.mainBundle
    if (languageOf(bundle.preferredLocalizations.firstOrNull() as? String) == "ru") return@lazy true

    val shipsRussian = bundle.localizations.any { languageOf(it as? String) == "ru" }
    if (shipsRussian) return@lazy false

    languageOf(NSLocale.preferredLanguages.firstOrNull() as? String) == "ru"
}

/** "ru-RU" / "ru_RU" → "ru". */
private fun languageOf(tag: String?): String? =
    tag?.lowercase()?.substringBefore('-')?.substringBefore('_')
