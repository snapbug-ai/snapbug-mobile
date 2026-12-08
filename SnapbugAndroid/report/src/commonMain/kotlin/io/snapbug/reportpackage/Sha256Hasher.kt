package io.snapbug.reportpackage

import org.kotlincrypto.hash.sha2.SHA256

internal class Sha256Hasher {
    private val digest = SHA256()

    fun update(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        digest.update(bytes, offset, length)
    }

    fun hexDigest(): String = digest.digest().toLowerHex()
}

private const val HEX = "0123456789abcdef"

internal fun ByteArray.toLowerHex(): String {
    val out = CharArray(size * 2)
    for (i in indices) {
        val b = this[i].toInt() and 0xFF
        out[i * 2] = HEX[b ushr 4]
        out[i * 2 + 1] = HEX[b and 0x0F]
    }
    return out.concatToString()
}
