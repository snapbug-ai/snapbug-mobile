package io.snapbug.sdk.debugfeedback.issues

/**
 * Фикс можно поставить на телефон, когда прогон Flow отчёта завершён: его ветка прошла
 * ревью и приёмку. Промежуточную ветку исполнителя демон ставить откажется.
 */
internal fun fixInstallable(flowStatus: String?): Boolean = flowStage(flowStatus) == FlowStage.DONE
