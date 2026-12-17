package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.debugfeedback.internal.Strings

/** Flow stage of a report delivered to the inspector ([TaskSummary.flowStatus]/[TaskDetail.flowStatus]). */
internal enum class FlowStage { INBOX, IN_PROGRESS, WAITING, DONE, STOPPED, CANCELLED, DISMISSED, SENT }

/**
 * `flowStatus` values exactly as the desktop sends them: `new`, `started`, `waiting`, `done`,
 * `failed`, `cancelled`, `dismissed`. `null` (no answer, or the field isn't supported) and any
 * unknown value (the protocol is compatible both ways — an old client must not break on a new
 * value) mean "sent, stage unknown".
 */
internal fun flowStage(flowStatus: String?): FlowStage = when (flowStatus) {
    "new" -> FlowStage.INBOX
    "started" -> FlowStage.IN_PROGRESS
    // The run waits for a human (questions, plan, acceptance); told apart from started by the run status.
    "waiting" -> FlowStage.WAITING
    "done" -> FlowStage.DONE
    "failed" -> FlowStage.STOPPED
    "cancelled" -> FlowStage.CANCELLED
    "dismissed" -> FlowStage.DISMISSED
    else -> FlowStage.SENT
}

internal fun flowStageLabel(stage: FlowStage): String = when (stage) {
    FlowStage.INBOX -> Strings.flowInInbox
    FlowStage.IN_PROGRESS -> Strings.flowInProgress
    FlowStage.WAITING -> Strings.flowWaiting
    FlowStage.DONE -> Strings.flowDone
    FlowStage.STOPPED -> Strings.flowStopped
    FlowStage.CANCELLED -> Strings.flowCancelled
    FlowStage.DISMISSED -> Strings.flowDismissed
    FlowStage.SENT -> Strings.issuesSent
}

/** A delivered report shows its Flow stage, an undelivered one its delivery ([reportBadge]). */
internal fun showsFlowStage(report: StoredReport): Boolean =
    !report.isDamaged && report.state.status == ReportStatus.SENT
