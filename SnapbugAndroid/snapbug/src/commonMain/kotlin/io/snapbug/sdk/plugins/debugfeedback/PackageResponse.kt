package io.snapbug.sdk.plugins.debugfeedback

/**
 * Ответ десктопа на передачу пакета `.snapbug` (`packageAccept` / `packageAck` / `packageReject`).
 * Сопоставляется с передачей по паре ([reportId], [transferId]): [transferId] устройство
 * генерирует заново на каждую попытку, поэтому поздний ответ прошлой попытки того же отчёта
 * не спутать с ответом текущей.
 */
sealed interface PackageResponse {
    val reportId: String
    val transferId: String

    /** Десктоп готов принимать чанки начиная с [offset] (докачка — ненулевой offset). Не терминальный. */
    data class Accept(
        override val reportId: String,
        override val transferId: String,
        val offset: Long,
    ) : PackageResponse

    /** Пакет принят целиком; [taskId] — задача, заведённая на десктопе. Терминальный. */
    data class Ack(
        override val reportId: String,
        override val transferId: String,
        val taskId: String,
    ) : PackageResponse

    /** Пакет отклонён; при [restart] = true передачу стоит один раз повторить с нуля. Терминальный. */
    data class Reject(
        override val reportId: String,
        override val transferId: String,
        val reason: String,
        val restart: Boolean,
    ) : PackageResponse
}
