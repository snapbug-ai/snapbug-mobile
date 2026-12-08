package io.snapbug.reportpackage

import kotlin.test.Test
import kotlin.test.assertEquals

class ChecksumTest {

    @Test
    fun `crc32 matches the standard check value`() {
        assertEquals(0xCBF43926L, Crc32.of("123456789".encodeToByteArray()))
        assertEquals(0L, Crc32.of(ByteArray(0)))
    }

    @Test
    fun `crc32 is the same when fed in pieces`() {
        val bytes = ByteArray(200_000) { (it * 31).toByte() }
        val crc = Crc32()
        crc.update(bytes, 0, 7)
        crc.update(bytes, 7, 100_000)
        crc.update(bytes, 100_007)
        assertEquals(Crc32.of(bytes), crc.value)
    }

    @Test
    fun `sha256 matches FIPS 180 vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256Hasher().hexDigest(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256Hasher().apply { update("abc".encodeToByteArray()) }.hexDigest(),
        )
    }

    @Test
    fun `sha256 is the same when fed in pieces`() {
        val bytes = ByteArray(200_000) { (it * 17).toByte() }
        val whole = Sha256Hasher().apply { update(bytes) }.hexDigest()
        val pieces = Sha256Hasher().apply {
            update(bytes, 0, 1)
            update(bytes, 1, 65_535)
            update(bytes, 65_536)
        }.hexDigest()
        assertEquals(whole, pieces)
    }
}
