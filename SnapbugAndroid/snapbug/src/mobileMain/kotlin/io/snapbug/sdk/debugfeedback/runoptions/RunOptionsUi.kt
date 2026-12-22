package io.snapbug.sdk.debugfeedback.runoptions

import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.flow.VerifyAvailability
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.reports.ReportRunOptions

internal data class SummaryPart(val text: String, val nonDefault: Boolean)

internal data class RunOptionsState(
    val showQuick: Boolean,
    val verifyEnabled: Boolean,
    val verifyDisabledReason: String?,
    val summary: List<SummaryPart>,
)

internal object RunOptionsUi {
    /** [availability] `null` means no answer from the desktop yet: treated as the default "On a device". */
    fun state(type: ReportType?, options: ReportRunOptions, autopilot: Boolean, availability: VerifyAvailability?): RunOptionsState {
        val idea = type == ReportType.IDEA
        val quick = !idea && options.runMode == ReportRunMode.QUICK
        val disabledReason = when {
            idea -> Strings.verifyReasonIdea
            quick -> Strings.verifyReasonQuick
            availability?.available == false -> reasonText(availability.reason)
            else -> null
        }
        val verifies = disabledReason == null && options.verify != ReportVerify.NONE
        return RunOptionsState(
            showQuick = !idea,
            verifyEnabled = disabledReason == null,
            verifyDisabledReason = disabledReason,
            summary = listOf(
                SummaryPart(if (quick) Strings.runSummaryQuick else Strings.runSummaryPlan, quick),
                SummaryPart(if (autopilot) Strings.runSummaryAutoOn else Strings.runSummaryAutoOff, autopilot),
                SummaryPart(if (verifies) Strings.runSummaryDevice else Strings.runSummaryNoVerify, !verifies),
            ),
        )
    }

    /** Suffix of the send confirmation: how it will be fixed and whether it is verified. */
    fun confirmation(options: ReportRunOptions, verifyOff: Boolean): String = listOf(
        if (options.runMode == ReportRunMode.QUICK) Strings.runSummaryQuick else Strings.runSummaryPlan,
        if (verifyOff) Strings.runSummaryNoVerify else Strings.runSentDevice,
    ).joinToString(" \u00b7 ")

    fun reasonText(code: String?): String = when (code) {
        "no_device" -> Strings.verifyReasonNoDevice
        "no_build" -> Strings.verifyReasonNoBuild
        "no_project" -> Strings.verifyReasonNoProject
        "ios_needs_mac" -> Strings.verifyReasonIosMac
        else -> Strings.verifyReasonOther
    }
}
