package io.snapbug.sdk.plugins.files.model.fromdevice

import io.snapbug.sdk.core.SnapbugEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class FilesResultDataModel(
    val requestId: String,
    val files: List<FileDataModel>,
) {
    fun toJson(): String {
        return SnapbugEncoder.json.encodeToString(this)
    }
}