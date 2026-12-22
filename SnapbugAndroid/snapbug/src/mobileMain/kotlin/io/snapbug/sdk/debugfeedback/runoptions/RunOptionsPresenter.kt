package io.snapbug.sdk.debugfeedback.runoptions

import io.snapbug.annotation.ReportSheetChoice
import io.snapbug.annotation.ReportSheetRunOptions
import io.snapbug.annotation.ReportSheetSummaryPart
import io.snapbug.reportpackage.ReportRunMode
import io.snapbug.reportpackage.ReportType
import io.snapbug.reportpackage.ReportVerify
import io.snapbug.sdk.debugfeedback.flow.VerifyAvailability
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.reports.AutopilotPreference
import io.snapbug.sdk.debugfeedback.reports.ReportRunChoice
import io.snapbug.sdk.debugfeedback.reports.ReportRunOptions
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import io.snapbug.sdk.debugfeedback.reports.reportRunChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The single state behind the "More options" block on every send screen. Reads and writes only the
 * per-report [choice], the persisted [autopilot] preference and the current report [type]; it never
 * resets the holder (screens do that when they open).
 */
internal class RunOptionsPresenter(
    private val choice: ReportRunChoice = reportRunChoice,
    private val autopilot: AutopilotPreference = reportAutopilot,
    private val type: () -> ReportType? = { reportTypeChoice.get() },
) {
    /** The desktop's last answer; `null` = no answer, which send sites treat as "On a device". */
    var availability: VerifyAvailability? = null
        private set
    private val state = MutableStateFlow(build())
    val model: StateFlow<ReportSheetRunOptions> = state.asStateFlow()

    fun onAvailability(value: VerifyAvailability?) {
        availability = value
        refresh()
    }

    /** The editor's Bug/Idea row changed (or the sheet came back from the editor). */
    fun onTypeChanged() {
        if (type() == ReportType.IDEA) choice.set(ReportRunOptions())
        refresh()
    }

    private fun refresh() {
        state.value = build()
    }

    private fun pickHow(mode: ReportRunMode?) {
        val current = choice.get()
        choice.set(if (mode == ReportRunMode.QUICK) ReportRunOptions(mode, null) else current.copy(runMode = mode))
        refresh()
    }

    private fun pickVerify(verify: ReportVerify?) {
        choice.set(choice.get().copy(verify = verify))
        refresh()
    }

    private fun build(): ReportSheetRunOptions {
        val options = choice.get()
        val auto = autopilot.isEnabled()
        val ui = RunOptionsUi.state(type(), options, auto, availability)
        val quick = options.runMode == ReportRunMode.QUICK
        val how = buildList {
            add(ReportSheetChoice(Strings.runSummaryPlan, !quick) { pickHow(null) })
            if (ui.showQuick) add(ReportSheetChoice(Strings.runQuick, quick) { pickHow(ReportRunMode.QUICK) })
        }
        val verifyNone = options.verify == ReportVerify.NONE
        val verify = if (!ui.verifyEnabled) {
            emptyList()
        } else {
            listOf(
                ReportSheetChoice(Strings.runVerifyDevice, !verifyNone) { pickVerify(null) },
                ReportSheetChoice(Strings.runVerifyNone, verifyNone) { pickVerify(ReportVerify.NONE) },
            )
        }
        return ReportSheetRunOptions(
            title = Strings.runOptions,
            summary = ui.summary.map { ReportSheetSummaryPart(it.text, it.nonDefault) },
            howLabel = Strings.runHow,
            howOptions = how,
            autoApproveLabel = Strings.autopilot,
            autoApproveHint = Strings.autopilotHint,
            autoApprove = auto,
            onAutoApprove = {
                autopilot.setEnabled(it)
                refresh()
            },
            verifyLabel = Strings.runVerify,
            verifyOptions = verify,
            verifyDisabledText = ui.verifyDisabledReason?.let(Strings::runVerifyUnavailable),
        )
    }

    companion object {
        /** True when the send will not be verified on a device: quick, idea, "Don't verify" or the desktop cannot. */
        fun verifyOff(options: ReportRunOptions, type: ReportType?, availability: VerifyAvailability?): Boolean =
            options.runMode == ReportRunMode.QUICK ||
                type == ReportType.IDEA ||
                options.verify == ReportVerify.NONE ||
                availability?.available == false
    }
}
