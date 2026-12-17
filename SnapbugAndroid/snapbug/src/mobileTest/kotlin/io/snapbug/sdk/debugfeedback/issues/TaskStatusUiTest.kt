package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TaskStatusUiTest {
    @Test fun `fix is installable only once its Flow run is done`() {
        assertTrue(fixInstallable("done"))
        listOf(null, "new", "started", "waiting", "failed", "cancelled", "dismissed").forEach {
            assertFalse(fixInstallable(it), "flowStatus=$it")
        }
    }

    @Test fun `project changes only before a run in Flow's real inbox statuses`() {
        listOf(null, "new", "cancelled", "dismissed").forEach { assertTrue(projectChangeable(it), "flowStatus=$it") }
        listOf("started", "waiting", "failed", "done", "rejected").forEach { assertFalse(projectChangeable(it), "flowStatus=$it") }
    }

    @Test fun `a project without a name reads as its id and only no project at all is not determined`() {
        assertEquals("p1", ProjectRef("p1", " ").label)
        assertEquals("Alpha", currentProjectLabel(ProjectRef("p1", "Alpha"), "p0", "Old"))
        assertEquals("p1", currentProjectLabel(ProjectRef("p1", ""), "p0", "Old"))
        assertEquals("Old", currentProjectLabel(null, "p0", "Old"))
        assertEquals("p0", currentProjectLabel(null, "p0", ""))
        assertNull(currentProjectLabel(null, null, null))
    }
}
