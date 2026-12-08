package io.snapbug.sdk.debugfeedback.collect

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One `key`/`value` pair from a SharedPreferences (Android) / UserDefaults (iOS, Plan 4) file. */
@Serializable
data class PrefEntry(val key: String, val value: String)

/** One preferences file (e.g. Android `shared_prefs/<name>.xml`) and its entries. */
@Serializable
data class PrefsFile(val file: String, val entries: List<PrefEntry>)

private val json = Json { encodeDefaults = true; explicitNulls = false }

/**
 * Serializes a list of [PrefsFile] snapshots into the `prefs.json` report-file
 * format: `[{"file":..., "entries":[{"key":...,"value":...}]}]`.
 *
 * Pure — no platform I/O — so it's the unit-testable seam. Platform code
 * (Android: shared_prefs XML-file enumeration; iOS: UserDefaults, Plan 4) only
 * builds the [PrefsFile] list and hands it here.
 */
internal fun prefsToJson(files: List<PrefsFile>): String =
    json.encodeToString(ListSerializer(PrefsFile.serializer()), files)
