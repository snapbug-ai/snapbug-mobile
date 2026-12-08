package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.random.Random

internal fun newTempDir(): Path {
    val dir = Path(SystemTemporaryDirectory, "snapbug-reports-test-${Random.nextLong().toULong().toString(16)}")
    SystemFileSystem.createDirectories(dir)
    return dir
}

internal fun Path.writeBytes(bytes: ByteArray) {
    SystemFileSystem.sink(this).buffered().use { it.write(bytes) }
}

internal fun Path.readBytes(): ByteArray = SystemFileSystem.source(this).buffered().use { it.readByteArray() }

internal fun Path.deleteRecursively() {
    val meta = SystemFileSystem.metadataOrNull(this) ?: return
    if (meta.isDirectory) SystemFileSystem.list(this).forEach { it.deleteRecursively() }
    SystemFileSystem.delete(this)
}
