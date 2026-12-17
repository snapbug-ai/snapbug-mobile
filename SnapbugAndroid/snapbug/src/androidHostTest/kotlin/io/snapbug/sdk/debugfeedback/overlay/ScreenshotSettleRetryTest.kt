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
    fun `a successful first capture does not wait or retry`() = runTest {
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
    fun `a failed capture is retried once after settle`() = runTest {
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
        // Order matters: a retry without waiting would hit the same not-yet-drawn window.
        assertEquals(listOf("capture", "settle", "capture"), order)
    }

    @Test
    fun `after settle the target is re-read instead of reusing the old one`() = runTest {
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
    fun `two failures in a row return null with no third attempt`() = runTest {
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
    fun `missing target returns null right away without capture`() = runTest {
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
    fun `target gone during settle returns null without a second capture`() = runTest {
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
