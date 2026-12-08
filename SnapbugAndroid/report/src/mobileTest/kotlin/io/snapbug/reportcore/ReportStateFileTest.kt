package io.snapbug.reportcore

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportStateFileTest {
    private val dir = newTempDir()
    private val file = Path(dir, "state.json")
    private val states = ReportStateFile(SystemFileSystem, file)

    @AfterTest fun cleanup() = dir.deleteRecursively()

    @Test
    fun `missing file loads as empty`() {
        assertEquals(emptyMap(), states.load())
    }

    @Test
    fun `save then load round-trips every field`() {
        val value = mapOf(
            "a" to ReportState(ReportStatus.SENT, 10, "ab".repeat(32), 1, sentAtMs = 5, attempts = 2, lastError = "x"),
            "b" to ReportState(ReportStatus.PENDING, 20, "cd".repeat(32), 2),
            "c" to ReportState(ReportStatus.PENDING, 30, "ef".repeat(32), 3, attempts = 1, lastError = "too_large", rejected = true),
        )
        states.save(value)
        assertEquals(value, states.load())
    }

    /** `state.json`, записанный до появления признака `rejected`: поля нет — отчёт не отвергнут. */
    @Test
    fun `old state json without the rejected field still loads`() {
        val sha = "ab".repeat(32)
        file.writeBytes(
            """{"a":{"status":"pending","size":10,"sha256":"$sha","createdAtMs":1,"attempts":1,"lastError":"too_large"}}"""
                .encodeToByteArray(),
        )
        val loaded = states.load()
        assertEquals(
            ReportState(ReportStatus.PENDING, 10, sha, 1, attempts = 1, lastError = "too_large", rejected = false),
            loaded["a"],
        )
    }

    @Test
    fun `status is written in lower case as the spec says`() {
        states.save(mapOf("a" to ReportState(ReportStatus.SENDING, 1, "00".repeat(32), 1)))
        assertTrue("\"sending\"" in file.readBytes().decodeToString())
    }

    @Test
    fun `corrupt file loads as empty instead of throwing`() {
        file.writeBytes("{not json".encodeToByteArray())
        assertEquals(emptyMap(), states.load())
    }

    @Test
    fun `unreadable file loads as empty instead of throwing IOException`() {
        // Каталог с именем state.json: fs.exists() видит его, а fs.source() на нём бросает
        // kotlinx.io.IOException — тот же исход, что и для битого JSON.
        SystemFileSystem.createDirectories(file)
        assertEquals(emptyMap(), states.load())
    }

    @Test
    fun `save leaves no temporary file behind`() {
        states.save(mapOf("a" to ReportState(ReportStatus.PENDING, 1, "00".repeat(32), 1)))
        assertFalse(SystemFileSystem.exists(Path(dir, "state.json.tmp")))
    }
}
