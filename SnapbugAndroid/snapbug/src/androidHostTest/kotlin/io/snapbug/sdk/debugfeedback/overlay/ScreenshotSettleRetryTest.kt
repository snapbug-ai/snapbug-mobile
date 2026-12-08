package io.snapbug.sdk.debugfeedback.overlay

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A capture that fails because the host window has not drawn a frame yet must not be the
 * final answer — that is the `Window doesn't have a backing surface!` case a user hits
 * when reporting right after the app returns to the front.
 */
class ScreenshotSettleRetryTest {

    @Test
    fun `успешный первый захват не ждёт и не повторяется`() = runTest {
        var captures = 0
        var settled = false

        val result = captureWithSettleRetry(
            readTarget = { "activity" },
            capture = { captures++; "file" },
            settle = { settled = true },
        )

        assertEquals("file", result)
        assertEquals(1, captures)
        assertTrue(!settled, "settle не должен вызываться после удачного захвата")
    }

    @Test
    fun `неудачный захват повторяется один раз после settle`() = runTest {
        val order = mutableListOf<String>()
        var attempt = 0

        val result = captureWithSettleRetry(
            readTarget = { "activity" },
            capture = {
                order += "capture"
                attempt++
                if (attempt == 1) null else "file"
            },
            settle = { order += "settle" },
        )

        assertEquals("file", result)
        // Порядок важен: повтор без ожидания попадёт в то же самое неотрисованное окно.
        assertEquals(listOf("capture", "settle", "capture"), order)
    }

    @Test
    fun `после settle цель перечитывается, а не берётся старая`() = runTest {
        val targets = mutableListOf("stale", "fresh")
        var index = 0
        val captured = mutableListOf<String>()

        val result = captureWithSettleRetry(
            readTarget = { targets[index++] },
            capture = { target ->
                captured += target
                if (target == "fresh") "file" else null
            },
            settle = {},
        )

        assertEquals("file", result)
        assertEquals(listOf("stale", "fresh"), captured)
    }

    @Test
    fun `две неудачи подряд дают null, третьей попытки нет`() = runTest {
        var captures = 0

        val result = captureWithSettleRetry<String, String>(
            readTarget = { "activity" },
            capture = { captures++; null },
            settle = {},
        )

        assertNull(result)
        assertEquals(2, captures)
    }

    @Test
    fun `отсутствие цели сразу даёт null без захвата`() = runTest {
        var captures = 0

        val result = captureWithSettleRetry<String, String>(
            readTarget = { null },
            capture = { captures++; "file" },
            settle = {},
        )

        assertNull(result)
        assertEquals(0, captures)
    }

    @Test
    fun `цель, исчезнувшая во время settle, даёт null без второго захвата`() = runTest {
        val targets = mutableListOf<String?>("stale", null)
        var index = 0
        var captures = 0

        val result = captureWithSettleRetry<String, String>(
            readTarget = { targets[index++] },
            capture = { captures++; null },
            settle = {},
        )

        assertNull(result)
        assertEquals(1, captures)
    }
}
