package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.debugfeedback.internal.Strings

/** Этап Flow для отчёта, доставленного в инспектор ([TaskSummary.flowStatus]/[TaskDetail.flowStatus]). */
internal enum class FlowStage { INBOX, IN_PROGRESS, WAITING, DONE, STOPPED, CANCELLED, DISMISSED, SENT }

/**
 * Значения `flowStatus` ровно такие, какие шлёт демон (см. Task 2): `new`, `started`, `waiting`, `done`,
 * `failed`, `cancelled`, `dismissed`. `null` (демон не ответил или поле не поддерживает) и
 * любое незнакомое значение (протокол совместим в обе стороны — старый клиент не должен падать
 * на новом значении) трактуются как «отправлено, этап неизвестен».
 */
internal fun flowStage(flowStatus: String?): FlowStage = when (flowStatus) {
    "new" -> FlowStage.INBOX
    "started" -> FlowStage.IN_PROGRESS
    // Прогон ждёт человека (вопросы, план, приёмка) — демон отличает его от started по статусу прогона.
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

/** Доставленный отчёт показывает этап Flow, недоставленный — доставку ([reportBadge]). */
internal fun showsFlowStage(report: StoredReport): Boolean =
    !report.isDamaged && report.state.status == ReportStatus.SENT
