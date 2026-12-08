package io.snapbug.sdk.debugfeedback.issues

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TaskStatusUiTest {
    @Test fun `fix is installable only once its Flow run is done`() {
        assertTrue(fixInstallable("done"))
        listOf(null, "new", "started", "waiting", "failed", "cancelled", "dismissed").forEach {
            assertFalse(fixInstallable(it), "flowStatus=$it")
        }
    }
}
