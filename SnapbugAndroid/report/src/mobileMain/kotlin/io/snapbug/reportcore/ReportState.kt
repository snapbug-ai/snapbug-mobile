package io.snapbug.reportcore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@InternalSnapbugApi
enum class ReportStatus {
    @SerialName("pending") PENDING,
    @SerialName("sending") SENDING,
    @SerialName("sent") SENT,
}

/**
 * Состояние отправки одного пакета. В пакет не пишется: пакет неизменяем, а статус меняется.
 * `size`/`sha256` считаются один раз при добавлении и при отправке не пересчитываются.
 * `createdAtMs` дублирует манифест, чтобы очередь упорядочивалась без чтения пакетов.
 */
@Serializable
@InternalSnapbugApi
data class ReportState(
    val status: ReportStatus,
    val size: Long,
    val sha256: String,
    val createdAtMs: Long,
    val sentAtMs: Long? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    /**
     * Пакет подхвачен при [ReportStore.open], но его отпечаток нельзя посчитать или манифест
     * нельзя прочитать. Такая запись остаётся в списке (`isCorrupt` в `StoredReport` — для
     * UI), но не отправляется: [ReportStore.pendingOldestFirst] её пропускает, иначе один
     * битый файл на диске стопорит очередь для всех остальных `pending`. Default `false`
     * держит старый `state.json` читаемым — там этого поля не было.
     */
    val corrupt: Boolean = false,
    /**
     * Десктоп отказал окончательно (`packageReject` без повтора): отчёт остаётся `pending` с
     * причиной в [lastError], но автоматический проход очереди его больше не берёт — иначе
     * пакет (до сотен МБ) уходил бы заново на каждом подключении. Повтор — только по кнопке
     * «Отправить снова» ([ReportStore.clearRejected]). Default `false` держит старый
     * `state.json` читаемым — там этого поля не было.
     */
    val rejected: Boolean = false,
)
