package io.snapbug.recorder.platform

import android.content.Context
import io.snapbug.sdk.SnapbugContext

private const val PREFS_NAME = "recorder_projects"
private const val KEY_PROJECTS = "desktop_projects"

actual fun platformProjectCacheStore(context: SnapbugContext): ProjectCacheStore {
    val prefs = context.context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return object : ProjectCacheStore {
        override fun read(): String? = prefs.getString(KEY_PROJECTS, null)
        override fun write(value: String) {
            prefs.edit().putString(KEY_PROJECTS, value).apply()
        }
    }
}
