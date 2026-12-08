package io.snapbug.sdk.plugins.sharedprefs

import android.content.Context
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel

internal actual fun buildSnapbugSharedPreferenceDataSource(
    context: SnapbugContext,
): SnapbugSharedPreferenceDataSource {
    return SnapbugSharedPreferenceDataSourceAndroid(context.context)
}

private class SnapbugSharedPreferenceDataSourceAndroid(
    private val context: Context,
) : SnapbugSharedPreferenceDataSource {

    override fun getSharedPreferences(): List<SnapbugSharedPreferenceModel> {
        val prefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
        if (!prefsDir.exists()) return emptyList()

        return prefsDir.listFiles()
            ?.filter { it.name.endsWith(".xml") }
            ?.map { file ->
                val name = file.name.removeSuffix(".xml")
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                SnapbugSharedPreferenceModel(
                    fileName = name,
                    entries = prefs.all.map { (key, value) ->
                        SnapbugSharedPreferenceModel.Entry(key = key, value = value?.toString() ?: "null")
                    },
                )
            } ?: emptyList()
    }

    override fun getSharedPreferenceValue(fileName: String, key: String): String? {
        val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
        return prefs.all[key]?.toString()
    }

    override fun setSharedPreferenceValue(fileName: String, key: String, value: String) {
        val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
        val currentValue = prefs.all[key]
        prefs.edit().apply {
            when (currentValue) {
                is Boolean -> putBoolean(key, value.toBoolean())
                is Int -> putInt(key, value.toIntOrNull() ?: 0)
                is Long -> putLong(key, value.toLongOrNull() ?: 0L)
                is Float -> putFloat(key, value.toFloatOrNull() ?: 0f)
                else -> putString(key, value)
            }
        }.apply()
    }
}
