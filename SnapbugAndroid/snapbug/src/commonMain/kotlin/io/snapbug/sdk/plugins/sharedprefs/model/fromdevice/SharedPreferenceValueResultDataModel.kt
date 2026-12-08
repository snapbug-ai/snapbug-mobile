package io.snapbug.sdk.plugins.sharedprefs.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class SharedPreferenceValueResultDataModel(
    val requestId: String,
    val sharedPreferenceName: String,
    val rows: List<PreferenceRowDataModel>,
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString(this)
    }
}