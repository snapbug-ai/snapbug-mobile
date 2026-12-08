package io.snapbug.sdk.plugins.sharedprefs

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.sharedprefs.model.SnapbugSharedPreferenceModel

internal actual fun buildSnapbugSharedPreferenceDataSource(context: SnapbugContext): SnapbugSharedPreferenceDataSource = object : SnapbugSharedPreferenceDataSource {
    override fun getSharedPreferences(): List<SnapbugSharedPreferenceModel> = emptyList()
    override fun getSharedPreferenceValue(fileName: String, key: String): String? = null
    override fun setSharedPreferenceValue(fileName: String, key: String, value: String) {}
}
