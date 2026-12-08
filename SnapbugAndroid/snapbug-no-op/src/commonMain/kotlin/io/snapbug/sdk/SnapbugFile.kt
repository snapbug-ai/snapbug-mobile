package io.snapbug.sdk

import io.snapbug.sdk.dsl.SnapbugMarker

@SnapbugMarker
expect class SnapbugFile

@SnapbugMarker
expect fun SnapbugFile.readBytes(): ByteArray
