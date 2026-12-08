package io.snapbug.sdk.debugfeedback.collect

/**
 * Pure (testable) serializer for the iOS prefs snapshot: NSUserDefaults is a single
 * flat key/value store (no per-file concept like Android's shared_prefs XML files), so
 * all entries land under one synthetic file named "NSUserDefaults".
 */
internal fun userDefaultsPrefsJson(entries: Map<String, String>): String =
    prefsToJson(listOf(PrefsFile("NSUserDefaults", entries.map { PrefEntry(it.key, it.value) })))
