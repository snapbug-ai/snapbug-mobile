package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.sdk.debugfeedback.internal.Strings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IosReportSubmissionTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun theConfirmationEndsWithHowTheReportWillBeFixedAndVerified() {
        Strings.forceRussianForTests = true
        val built = BuildResult.Built("fb-1-abcdef")

        val message = IosReportSubmission.messageFor(built, ReportRunOptions(ReportRunMode.QUICK), verifyOff = true)

        assertTrue(message.endsWith(" · Быстро · без проверки"), message)
        assertEquals(IosReportSubmission.messageFor(built), message.substringBefore(" · "))
    }

    @Test
    fun aDefaultRunSaysItIsVerifiedOnADevice() {
        Strings.forceRussianForTests = false

        val message = IosReportSubmission.messageFor(BuildResult.Built("fb-1-abcdef"), ReportRunOptions(), verifyOff = false)

        assertTrue(message.startsWith(Strings.issueSavedNotConnected + " · "), message)
        assertTrue(message.endsWith(Strings.runSentDevice), message)
    }

    @Test
    fun withoutRunOptionsTheConfirmationIsUnchanged() {
        Strings.forceRussianForTests = true

        assertEquals(Strings.issueSavedNotConnected, IosReportSubmission.messageFor(BuildResult.Built("fb-1-abcdef")))
    }
}
