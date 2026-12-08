package io.snapbug.sdk.debugfeedback

import io.snapbug.reportcore.ReportStore
import io.snapbug.sdk.debugfeedback.shake.ShakeSensitivity

/**
 * Runtime configuration for the Debug Feedback SDK.
 *
 * - [enabled]: master switch. Renders the overlay and keeps the timeline recorder running.
 * - [screenNameProvider]: optional lambda returning the current screen id
 *   for timeline / task metadata.
 * - [collectTimeline]: if `true`, attach a ring-buffer recorder that captures events.
 * - [timelineMaxEvents] / [timelineMaxAgeSeconds]: границы кольцевого буфера.
 *   Окно — 180 с: пока человек заметил баг, нажал на пузырь и написал описание,
 *   минуты не хватало, ранний контекст вытеснялся.
 * - [appVersion]: optional string included in task metadata.
 * - [shakeToOpen]: встряхивание устройства поднимает оверлей и открывает меню.
 *   Потолок возможностей: при `false` пользовательского тоггла в меню нет вовсе.
 * - [shakeSensitivity]: насколько сильно надо тряхнуть. `LOW` — самый требовательный.
 * - [maxReportStorageBytes]: сколько места на диске могут занять готовые пакеты отчётов.
 *   Сверх лимита удаляются старейшие уже отправленные; неотправленные не удаляются никогда.
 *   Читается один раз, при первом запуске SDK в процессе.
 */
data class DebugFeedbackConfig(
    val enabled: Boolean = true,
    val screenNameProvider: (() -> String?)? = null,
    val collectTimeline: Boolean = true,
    val timelineMaxEvents: Int = 200,
    val timelineMaxAgeSeconds: Int = 180,
    val appVersion: String? = null,
    val shakeToOpen: Boolean = true,
    val shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM,
    val maxReportStorageBytes: Long = DEFAULT_MAX_REPORT_STORAGE_BYTES,
) {
    companion object {
        /** Лимит хранилища пакетов по умолчанию: 500 МиБ. */
        const val DEFAULT_MAX_REPORT_STORAGE_BYTES: Long = ReportStore.DEFAULT_MAX_BYTES
    }
}
