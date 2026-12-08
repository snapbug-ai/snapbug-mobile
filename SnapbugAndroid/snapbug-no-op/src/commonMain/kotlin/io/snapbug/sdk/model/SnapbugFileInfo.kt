package io.snapbug.sdk.model

import io.snapbug.sdk.dsl.SnapbugMarker

@SnapbugMarker
data class SnapbugFileInfo(
    val path: String,
    val requestId: String,
)
