package io.snapbug.reportpackage

import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** Size and sha256 of the whole package file, as the sender declares them in `packageOffer`. */
data class PackageDigest(val size: Long, val sha256: String) {
    companion object {
        fun of(path: Path, fs: FileSystem = SystemFileSystem): PackageDigest {
            val sha = Sha256Hasher()
            val buffer = ByteArray(COPY_BUFFER)
            var size = 0L
            fs.source(path).buffered().use { src ->
                while (true) {
                    val n = src.readAtMostTo(buffer, 0, buffer.size)
                    if (n == -1) break
                    sha.update(buffer, 0, n)
                    size += n
                }
            }
            return PackageDigest(size, sha.hexDigest())
        }
    }
}

internal const val COPY_BUFFER = 64 * 1024
