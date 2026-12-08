package io.snapbug.sdk

actual class SnapbugFile(val path: String)

@io.snapbug.sdk.dsl.SnapbugMarker
actual fun SnapbugFile.readBytes(): ByteArray = ByteArray(0)
