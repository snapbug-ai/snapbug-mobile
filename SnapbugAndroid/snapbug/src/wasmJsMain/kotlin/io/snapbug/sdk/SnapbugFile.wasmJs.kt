package io.snapbug.sdk

import io.snapbug.sdk.dsl.SnapbugMarker

@SnapbugMarker
actual class SnapbugFile

@io.snapbug.sdk.dsl.SnapbugMarker
actual fun SnapbugFile.readBytes(): ByteArray = ByteArray(0)
