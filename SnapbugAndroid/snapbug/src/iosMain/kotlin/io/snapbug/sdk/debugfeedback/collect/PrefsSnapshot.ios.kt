package io.snapbug.sdk.debugfeedback.collect

import platform.Foundation.NSUserDefaults

/**
 * iOS SHARED_PREFS snapshot: enumerate NSUserDefaults.standardUserDefaults and
 * stringify every value. Best-effort — returns null on any failure (caller wraps
 * in runCatching too). Mirrors androidMain `collectPrefsJson()`.
 */
internal fun collectPrefsJson(): String? = runCatching {
    val dict = NSUserDefaults.standardUserDefaults.dictionaryRepresentation()
    val entries = buildMap<String, String> {
        for ((k, v) in dict) {
            val key = k as? String ?: continue
            put(key, v?.toString() ?: "null")
        }
    }
    userDefaultsPrefsJson(entries)
}.getOrNull()
