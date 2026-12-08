package io.snapbug.sdk

import java.io.File

actual class SnapbugFile(
    val file: File
)

@io.snapbug.sdk.dsl.SnapbugMarker
actual fun SnapbugFile.readBytes(): ByteArray = file.readBytes()