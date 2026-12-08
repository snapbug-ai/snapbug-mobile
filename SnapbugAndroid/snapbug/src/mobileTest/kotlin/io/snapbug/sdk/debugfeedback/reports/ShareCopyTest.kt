package io.snapbug.sdk.debugfeedback.reports

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShareCopyTest {
    private val dir = newTempDir()
    private val shareDir = Path(dir, "snapbug_share")

    @AfterTest fun cleanup() = dir.deleteRecursively()

    /** Больше буфера копирования и не кратно ему: проверяются и полные, и хвостовой куски. */
    private val payload = ByteArray(SHARE_COPY_BUFFER * 3 + 123) { (it * 31 + 7).toByte() }

    private fun source(bytes: ByteArray = payload): Path = Path(dir, "r1.snapbug").apply { writeBytes(bytes) }

    @Test
    fun `copy matches the source byte for byte`() {
        val copy = copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug", expectedSize = payload.size.toLong())

        assertEquals(Path(shareDir, "r1.snapbug"), copy)
        assertContentEquals(payload, copy.readBytes())
    }

    @Test
    fun `a new share removes the previous copies`() {
        SystemFileSystem.createDirectories(shareDir)
        Path(shareDir, "old.snapbug").writeBytes(byteArrayOf(1))
        Path(shareDir, "old.jpg").writeBytes(byteArrayOf(2))

        copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug")

        assertEquals(listOf("r1.snapbug"), SystemFileSystem.list(shareDir).map { it.name })
    }

    @Test
    fun `missing source fails and leaves no partial copy`() {
        assertFailsWith<Exception> {
            copyForShare(SystemFileSystem, Path(dir, "gone.snapbug"), shareDir, "gone.snapbug")
        }
        assertFalse(SystemFileSystem.exists(Path(shareDir, "gone.snapbug")))
    }

    @Test
    fun `size mismatch fails and removes the copy`() {
        assertFailsWith<Exception> {
            copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug", expectedSize = payload.size + 1L)
        }
        assertTrue(SystemFileSystem.list(shareDir).isEmpty())
    }

    @Test
    fun `screenshot bytes replace the previous copies too`() {
        copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug")

        val shot = writeForShare(SystemFileSystem, byteArrayOf(9, 8, 7), shareDir, "r1.jpg")

        assertContentEquals(byteArrayOf(9, 8, 7), shot.readBytes())
        assertEquals(listOf("r1.jpg"), SystemFileSystem.list(shareDir).map { it.name })
    }

    @Test
    fun `a new share keeps part files that a parallel share is still writing`() {
        SystemFileSystem.createDirectories(shareDir)
        val inFlight = Path(shareDir, "r0.snapbug.abc.part").apply { writeBytes(byteArrayOf(1)) }

        copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug")

        assertTrue(SystemFileSystem.exists(inFlight))
        assertEquals(setOf("r0.snapbug.abc.part", "r1.snapbug"), SystemFileSystem.list(shareDir).map { it.name }.toSet())
    }

    @Test
    fun `a failed copy leaves neither the target nor its part file`() {
        assertFailsWith<Exception> {
            copyForShare(SystemFileSystem, source(), shareDir, "r1.snapbug", expectedSize = 1L)
        }
        assertEquals(emptyList(), SystemFileSystem.list(shareDir).map { it.name })
    }
}
