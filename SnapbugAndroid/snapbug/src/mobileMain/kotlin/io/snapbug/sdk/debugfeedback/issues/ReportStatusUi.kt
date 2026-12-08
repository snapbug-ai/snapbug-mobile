package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.annotation.AnnotationDataType
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.StoredReport

/** Вид бейджа отчёта в списке и на экране отчёта. Цвет выбирает платформа по виду. */
internal enum class ReportBadgeKind { SENT, SENDING, ON_DEVICE, NOT_SENT, CORRUPT }

/**
 * Бейдж отчёта: [label] — короткая надпись в бейдже, [detail] — пояснение отдельной строкой
 * (локализованная причина неудачной отправки, без повтора «не отправлено»), `null` — пояснения нет.
 */
internal class ReportBadge(val kind: ReportBadgeKind, val label: String, val detail: String? = null)

/**
 * Повреждён ли отчёт: пакет не читается ([StoredReport.isCorrupt]) или помечен битым при
 * открытии хранилища ([io.snapbug.reportcore.ReportState.corrupt]). Такой отчёт
 * очередь не отправляет, поэтому и кнопка отправки ему не положена.
 */
internal val StoredReport.isDamaged: Boolean get() = isCorrupt || state.corrupt

/**
 * Бейдж по состоянию отправки. Повреждение важнее статуса: повреждённый `pending` не уйдёт
 * никогда, и «на устройстве» обещало бы отправку, которой не будет.
 */
internal fun reportBadge(report: StoredReport): ReportBadge {
    if (report.isDamaged) return ReportBadge(ReportBadgeKind.CORRUPT, Strings.issuesCorrupt)
    return when (report.state.status) {
        ReportStatus.SENT -> ReportBadge(ReportBadgeKind.SENT, Strings.issuesSent)
        ReportStatus.SENDING -> ReportBadge(ReportBadgeKind.SENDING, Strings.issuesSending)
        ReportStatus.PENDING -> {
            val error = report.state.lastError?.takeIf { it.isNotBlank() }
            if (error == null) {
                ReportBadge(ReportBadgeKind.ON_DEVICE, Strings.issuesOnDevice)
            } else {
                ReportBadge(ReportBadgeKind.NOT_SENT, Strings.issuesNotSent, sendFailureText(sendFailureOf(error)))
            }
        }
    }
}

/** Причина неудачной отправки в том виде, в каком её можно показать пользователю. */
internal enum class SendFailure { TOO_LARGE, DISK_FULL, DESKTOP_OUTDATED, REJECTED, DESKTOP_ERROR, TRANSFER }

/**
 * Код отказа десктопа → причина для пользователя. Очередь пишет в `lastError` причину отказа
 * как есть: у [io.snapbug.reportcore.DeliveryOutcome.Rejected] это код из
 * `packageReject.reason` (`too_large`, `disk_full`, `id_conflict`, …), у временной неудачи —
 * текст транспорта или исключения («channel stalled», «transport changed», таймауты). Коды
 * отказа — те, что шлёт десктоп (`PackageReceiver`, приём пакета в `DebugFeedbackRepositoryImpl`,
 * включая `InvalidPackageReason` в нижнем регистре; порча записи внутри пакета —
 * `entry_checksum_mismatch`, а `checksum_mismatch` — повторяемая порча передачи). Всё незнакомое — [SendFailure.TRANSFER]:
 * сырой текст пользователю не показывается, он остаётся в `state.json`.
 */
internal fun sendFailureOf(lastError: String): SendFailure = when (lastError.trim().lowercase()) {
    "too_large" -> SendFailure.TOO_LARGE
    "disk_full" -> SendFailure.DISK_FULL
    // Десктоп не знает `formatVersion` пакета: таблица ошибок спеки — «обновите десктоп».
    "unsupported_version" -> SendFailure.DESKTOP_OUTDATED
    "id_conflict", "report_id_mismatch", "bad_report_id", "bad_offer", "bad_path",
    "corrupt_structure", "unsupported_entry", "bad_order", "bad_manifest",
    "manifest_mismatch", "entry_checksum_mismatch",
    -> SendFailure.REJECTED
    "io_error", "internal_error" -> SendFailure.DESKTOP_ERROR
    else -> SendFailure.TRANSFER
}

internal fun sendFailureText(failure: SendFailure): String = when (failure) {
    SendFailure.TOO_LARGE -> Strings.issuesFailureTooLarge
    SendFailure.DISK_FULL -> Strings.issuesFailureDiskFull
    SendFailure.DESKTOP_OUTDATED -> Strings.issuesFailureDesktopOutdated
    SendFailure.REJECTED -> Strings.issuesFailureRejected
    SendFailure.DESKTOP_ERROR -> Strings.issuesFailureDesktopError
    SendFailure.TRANSFER -> Strings.issuesFailureTransfer
}

/**
 * Можно ли запустить отправку с этого отчёта: только неповреждённый `pending` — в том числе
 * отвергнутый десктопом ([io.snapbug.reportcore.ReportState.rejected]): сам он
 * больше не уходит, и кнопка — единственный способ его повторить. Подключение проверяет
 * вызывающий — без него «Отправить снова» ничего не делает.
 */
internal fun canResend(report: StoredReport): Boolean =
    !report.isDamaged && report.state.status == ReportStatus.PENDING

/** Удалять нельзя только то, что прямо сейчас отправляется. */
internal fun canDelete(report: StoredReport): Boolean = report.state.status != ReportStatus.SENDING

/** Видео-отчёт — в пакете есть запись видео; иначе отчёт считается скриншотом. */
internal fun isVideoReport(report: StoredReport): Boolean =
    report.manifest?.files?.any { it.path == PackagePaths.VIDEO } == true

/** Есть ли в пакете первый скриншот — есть ли чем поделиться. */
internal fun hasFirstScreenshot(report: StoredReport): Boolean =
    report.manifest?.files?.any { it.path == PackagePaths.screenshot(0) } == true

/**
 * Есть ли на скриншотах отчёта размытие. Оригинал такого отчёта отдавать наружу («Поделиться»)
 * нельзя: пользователь скрыл часть экрана, а размыто это только на отрисованной копии
 * (`PackagePaths.annotatedScreenshot`). Нет копии — делиться нечем. Нечитаемый манифест
 * считается размытым: что на нём скрыто, неизвестно.
 */
internal fun hasBlur(report: StoredReport): Boolean {
    val manifest = report.manifest ?: return true
    // Сравнение — как при обратном разборе в `ReportDraftFactory.pixelAnnotationsOf`: пишется имя в нижнем регистре.
    return manifest.annotations.any { it.type.equals(AnnotationDataType.BLUR.name, ignoreCase = true) }
}

/**
 * Какую запись пакета отдавать в «Поделиться», или `null` — делиться нечем (кнопки нет).
 * Отрисованная копия первого скриншота приоритетнее: на ней размыто то, что пользователь скрыл.
 * Её нет — оригинал, но только если размытия в отчёте нет ([hasBlur]): иначе наружу ушло бы
 * то, что пользователь закрыл.
 */
internal fun shareableScreenshotPath(report: StoredReport): String? {
    val files = report.manifest?.files ?: return null
    val annotated = PackagePaths.annotatedScreenshot(0)
    if (files.any { it.path == annotated }) return annotated
    val original = PackagePaths.screenshot(0)
    if (files.none { it.path == original } || hasBlur(report)) return null
    return original
}
