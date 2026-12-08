package io.snapbug.sdk.debugfeedback.collect

import android.content.Context
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import java.io.File

/**
 * Enumerates every XML file under `<dataDir>/shared_prefs` for the currently
 * bound app [Context] and serializes it to the `prefs.json` report-file format
 * (see [prefsToJson]).
 *
 * This mirrors the enumeration logic of the (dormant) SharedPreferences
 * inspector plugin (`SnapbugSharedPreferenceDataSourceAndroid.getSharedPreferences()`
 * in `:snapbug`) but is a standalone copy — debug-feedback (`mobileMain`) does not depend
 * on that module's internals.
 *
 * Best-effort: returns `null` if no app [Context] is currently bound (SDK not
 * initialised) or if there are no shared_prefs files to report. Never throws —
 * any per-file read failure is skipped rather than aborting the whole snapshot.
 */
internal fun collectPrefsJson(): String? {
    val context = SnapbugDebugFeedbackSdk.currentAppContext() ?: return null
    val files = enumerateSharedPrefs(context)
    if (files.isEmpty()) return null
    return prefsToJson(files)
}

private fun enumerateSharedPrefs(context: Context): List<PrefsFile> {
    val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
    val xmlFiles = prefsDir.listFiles()?.filter { it.name.endsWith(".xml") } ?: return emptyList()
    return xmlFiles.mapNotNull { file ->
        runCatching {
            val name = file.name.removeSuffix(".xml")
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            PrefsFile(
                file = name,
                entries = prefs.all.map { (key, value) -> PrefEntry(key, value?.toString() ?: "null") },
            )
        }.getOrNull()
    }
}
