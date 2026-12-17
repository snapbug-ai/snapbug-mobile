package io.snapbug.reportpackage

/** CRC-32 (IEEE 802.3), as zip requires. commonMain has no `java.util.zip.CRC32`. */
internal class Crc32 {
    private var crc = -1

    fun update(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        var c = crc
        for (i in offset until offset + length) {
            c = TABLE[(c xor bytes[i].toInt()) and 0xFF] xor (c ushr 8)
        }
        crc = c
    }

    val value: Long get() = crc.inv().toLong() and 0xFFFFFFFFL

    companion object {
        private val TABLE = IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) (0xEDB88320.toInt() xor (c ushr 1)) else (c ushr 1) }
            c
        }

        fun of(bytes: ByteArray): Long = Crc32().apply { update(bytes) }.value
    }
}
