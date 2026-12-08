package io.snapbug.sdk.debugfeedback.internal

import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * `Locale.getDefault()` alone is NOT the device language on Android 7+ (SNA-78).
 *
 * At process start the framework narrows the user's language list down to the first entry
 * the APK has *Android resources* for — with English always counted as supported
 * (`LocaleList.getFirstMatchWithEnglishSupported`) — and makes that the JVM default. A host
 * app localized outside `res/values-ru` (Compose Multiplatform resources, server-side
 * translations, hardcoded Russian) on a device whose languages are `[ru, en]` therefore gets
 * `Locale.getDefault() == en`, and the overlay — whose strings live in code, not in
 * resources — came up English on a Russian device. Same trap the iOS actual documents for
 * `NSBundle.preferredLocalizations`.
 *
 * `LocaleList.getDefault()` keeps the user's own ordering (or the app's explicit choice:
 * `Locale.setDefault(x)` rebuilds it with `x` first, and an Android 13 per-app language
 * becomes the process list), so its head is what the person actually reads.
 */
internal actual val isRussianLocale: Boolean
    get() = overlaySpeaksRussian(
        processDefault = Locale.getDefault(),
        userPreferred = userPreferredLocale(),
    )

/**
 * Russian when either the process default (the app explicitly chose Russian) or the
 * user's top-preferred language (the device is Russian, whatever resources the APK
 * happens to ship) is Russian.
 */
internal fun overlaySpeaksRussian(processDefault: Locale?, userPreferred: Locale?): Boolean =
    processDefault?.language == "ru" || userPreferred?.language == "ru"

private fun userPreferredLocale(): Locale? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
    // Nullable on purpose: host unit tests run against the android.jar stub with
    // isReturnDefaultValues, where getDefault() is null and size() is 0.
    val list: LocaleList? = LocaleList.getDefault()
    return list?.takeIf { it.size() > 0 }?.get(0)
}
