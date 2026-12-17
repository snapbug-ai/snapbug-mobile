package io.snapbug.recorder.report

import io.snapbug.sdk.debugfeedback.SnapbugReports
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportSaverTest {
    @Test
    fun savedWhileConnectedIsSending() {
        assertEquals(ReportOutcome.Sending, outcomeOf(SnapbugReports.Result.Saved("r1"), connected = true))
    }

    @Test
    fun savedOfflineIsQueued() {
        assertEquals(ReportOutcome.SavedOffline, outcomeOf(SnapbugReports.Result.Saved("r1"), connected = false))
    }

    @Test
    fun failureIsFailed() {
        assertEquals(ReportOutcome.Failed, outcomeOf(SnapbugReports.Result.Failed("disk full"), connected = true))
    }
}
