package io.snapbug.sdk.core

import io.snapbug.sdk.SnapbugFile
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.model.SnapbugFileInfo

internal interface SnapbugFileSender {

    @SnapbugMarker
    suspend fun send(file: SnapbugFile, infos: SnapbugFileInfo)

}