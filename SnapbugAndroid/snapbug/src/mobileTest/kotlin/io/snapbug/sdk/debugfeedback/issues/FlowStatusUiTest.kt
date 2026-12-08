package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportSource
import io.snapbug.reportcore.ReportState
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlowStatusUiTest {

    private fun report(
        status: ReportStatus,
        readable: Boolean = true,
        corruptState: Boolean = false,
    ) = StoredReport(
        reportId = "r1",
        state = ReportState(
            status = status,
            size = 10,
            sha256 = "0".repeat(64),
            createdAtMs = 1,
            corrupt = corruptState,
        ),
        manifest = if (readable) {
            ReportManifest(
                reportId = "r1",
                createdAtMs = 1,
                source = ReportSource.ANDROID_SDK,
                files = emptyList(),
                annotations = emptyList(),
            )
        } else {
            null
        },
        thumbnail = null,
    )

    @Test
    fun `each known flowStatus maps to its own stage`() {
        assertEquals(FlowStage.INBOX, flowStage("new"))
        assertEquals(FlowStage.IN_PROGRESS, flowStage("started"))
        assertEquals(FlowStage.WAITING, flowStage("waiting"))
        assertEquals(FlowStage.DONE, flowStage("done"))
        assertEquals(FlowStage.STOPPED, flowStage("failed"))
        assertEquals(FlowStage.CANCELLED, flowStage("cancelled"))
        assertEquals(FlowStage.DISMISSED, flowStage("dismissed"))
    }

    @Test
    fun `missing or unknown flowStatus falls back to sent`() {
        assertEquals(FlowStage.SENT, flowStage(null))
        assertEquals(FlowStage.SENT, flowStage("weird"))
    }

    @Test
    fun `every stage has a non-empty label`() {
        FlowStage.entries.forEach { stage ->
            assertTrue(flowStageLabel(stage).isNotBlank())
        }
    }

    @Test
    fun `only an undamaged sent report shows the flow stage`() {
        assertTrue(showsFlowStage(report(ReportStatus.SENT)))
        assertFalse(showsFlowStage(report(ReportStatus.SENDING)))
        assertFalse(showsFlowStage(report(ReportStatus.PENDING)))
        assertFalse(showsFlowStage(report(ReportStatus.SENT, corruptState = true)))
    }
}
