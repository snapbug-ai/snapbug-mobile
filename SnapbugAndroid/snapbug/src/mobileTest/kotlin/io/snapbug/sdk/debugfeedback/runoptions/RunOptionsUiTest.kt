package io.snapbug.sdk.debugfeedback.runoptions

import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.flow.VerifyAvailability
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.reports.ReportRunOptions
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunOptionsUiTest {
    @BeforeTest fun russian() { Strings.forceRussianForTests = true }

    @AfterTest fun reset() { Strings.forceRussianForTests = null }

    @Test fun `defaults read as plan and approval and device and nothing is accented`() {
        val s = RunOptionsUi.state(type = null, options = ReportRunOptions(), autopilot = false, availability = null)
        assertEquals(listOf("С планом", "план на одобрение", "на устройстве"), s.summary.map { it.text })
        assertTrue(s.summary.none { it.nonDefault })
        assertTrue(s.showQuick)
        assertTrue(s.verifyEnabled)
    }

    @Test fun `quick and auto-approve and no verification are accented`() {
        val s = RunOptionsUi.state(null, ReportRunOptions(ReportRunMode.QUICK, null), autopilot = true, availability = null)
        assertEquals(listOf("Быстро", "принимаю сам", "без проверки"), s.summary.map { it.text })
        assertEquals(listOf(true, true, true), s.summary.map { it.nonDefault })
        assertFalse(s.verifyEnabled)
        assertEquals("в быстром режиме проверки нет", s.verifyDisabledReason)
    }

    @Test fun `idea hides quick and has no device verification`() {
        val s = RunOptionsUi.state(ReportType.IDEA, ReportRunOptions(), autopilot = false, availability = null)
        assertFalse(s.showQuick)
        assertFalse(s.verifyEnabled)
        assertEquals("идею не проверяют на устройстве", s.verifyDisabledReason)
    }

    @Test fun `desktop says unavailable - row is grey with the localized reason`() {
        val s = RunOptionsUi.state(null, ReportRunOptions(), false, VerifyAvailability(false, "no_device"))
        assertFalse(s.verifyEnabled)
        assertEquals("нет подключённого устройства", s.verifyDisabledReason)
        assertEquals("без проверки", s.summary.last().text)
        assertEquals("недоступно", RunOptionsUi.reasonText("something_new"))
    }

    @Test fun `user chose none - verify row stays enabled and summary says no verification`() {
        val s = RunOptionsUi.state(null, ReportRunOptions(verify = ReportVerify.NONE), false, VerifyAvailability(true, null))
        assertTrue(s.verifyEnabled)
        assertEquals("без проверки", s.summary.last().text)
    }

    @Test fun `confirmation after send`() {
        assertEquals("С планом · проверка на устройстве", RunOptionsUi.confirmation(ReportRunOptions(), verifyOff = false))
        assertEquals("Быстро · без проверки", RunOptionsUi.confirmation(ReportRunOptions(ReportRunMode.QUICK, null), verifyOff = true))
    }

    @Test fun `english strings`() {
        Strings.forceRussianForTests = false
        assertEquals("Auto-approve plan", Strings.autopilot)
        assertEquals("More options", Strings.runOptions)
    }
}
