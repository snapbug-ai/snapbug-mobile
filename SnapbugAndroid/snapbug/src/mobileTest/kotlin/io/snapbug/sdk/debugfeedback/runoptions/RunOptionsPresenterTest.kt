package io.snapbug.sdk.debugfeedback.runoptions

import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.flow.VerifyAvailability
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.reports.InMemoryAutopilotPreference
import io.snapbug.sdk.debugfeedback.reports.ReportRunChoice
import io.snapbug.sdk.debugfeedback.reports.ReportRunOptions
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunOptionsPresenterTest {
    private val choice = ReportRunChoice()
    private val autopilot = InMemoryAutopilotPreference()
    private var t: ReportType? = null

    private fun presenter() = RunOptionsPresenter(choice, autopilot) { t }

    @BeforeTest fun russian() { Strings.forceRussianForTests = true }

    @AfterTest fun reset() { Strings.forceRussianForTests = null }

    @Test fun `defaults - plan and approval and device and nothing written`() {
        val p = presenter()
        val m = p.model.value
        assertEquals("С планом · план на одобрение · на устройстве", m.summaryText())
        assertEquals(listOf("С планом", "Быстро поправить"), m.howOptions.map { it.label })
        assertNull(m.verifyDisabledText)
        assertEquals(ReportRunOptions(), choice.get())
    }

    @Test fun `picking quick writes the holder and greys verification and clears verify`() {
        val p = presenter()
        p.model.value.verifyOptions.single { it.label == "Не проверять" }.onSelect()
        assertEquals(ReportVerify.NONE, choice.get().verify)
        p.model.value.howOptions.single { it.label == "Быстро поправить" }.onSelect()
        assertEquals(ReportRunOptions(ReportRunMode.QUICK, null), choice.get())
        assertEquals("недоступно · в быстром режиме проверки нет", p.model.value.verifyDisabledText)
    }

    @Test fun `auto-approve writes the persisted preference`() {
        val p = presenter()
        p.model.value.onAutoApprove(true)
        assertTrue(autopilot.isEnabled())
        assertEquals("принимаю сам", p.model.value.summary[1].text)
        assertTrue(p.model.value.summary[1].accent)
    }

    @Test fun `idea hides quick and resets run options`() {
        val p = presenter()
        p.model.value.howOptions.single { it.label == "Быстро поправить" }.onSelect()
        t = ReportType.IDEA
        p.onTypeChanged()
        assertEquals(listOf("С планом"), p.model.value.howOptions.map { it.label })
        assertEquals(ReportRunOptions(), choice.get())
        assertEquals("недоступно · идею не проверяют на устройстве", p.model.value.verifyDisabledText)
    }

    @Test fun `desktop availability greys the row with a localized reason`() {
        val p = presenter()
        p.onAvailability(VerifyAvailability(false, "no_build"))
        assertEquals("недоступно · нет сборки в настройках проекта", p.model.value.verifyDisabledText)
        assertTrue(RunOptionsPresenter.verifyOff(ReportRunOptions(), null, VerifyAvailability(false, "no_build")))
        assertFalse(RunOptionsPresenter.verifyOff(ReportRunOptions(), null, null))
    }

    @Test fun `two presenters over one holder see the same choice`() {
        presenter().model.value.howOptions.single { it.label == "Быстро поправить" }.onSelect()
        assertEquals("Быстро", presenter().model.value.summary[0].text)
    }

    @Test fun `a cleared answer after a lost connection brings verification back to the default`() {
        val p = presenter()
        p.onAvailability(VerifyAvailability(available = false, reason = "no_device"))
        assertEquals("недоступно · нет подключённого устройства", p.model.value.verifyDisabledText)

        p.onAvailability(null)

        assertNull(p.availability)
        assertNull(p.model.value.verifyDisabledText)
        assertEquals("С планом · план на одобрение · на устройстве", p.model.value.summaryText())
        assertFalse(RunOptionsPresenter.verifyOff(choice.get(), t, p.availability))
    }
}
