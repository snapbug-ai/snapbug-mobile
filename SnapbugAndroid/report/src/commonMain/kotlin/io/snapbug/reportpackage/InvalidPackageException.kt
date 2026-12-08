package io.snapbug.reportpackage

/** Почему пакет отклонён. Получатель показывает причину пользователю и шлёт её отправителю. */
enum class InvalidPackageReason {
    /** Нарушен один из [PackageLimits]: файл больше maxPackageBytes, манифест больше
     *  maxManifestBytes, превью больше maxThumbnailBytes или записей больше maxEntries.
     *  Читатель отклоняет уже собранный пакет; писатель — до того, как что-то попало на диск. */
    TOO_LARGE,
    /** Структура zip нарушена: обрыв, неизвестная сигнатура, центральный каталог не совпал, хвост после конца архива. */
    CORRUPT_STRUCTURE,
    /** Сжатие, флаги, extra-поля, атрибуты — всё, чего наш писатель не пишет. */
    UNSUPPORTED_ENTRY,
    /** Путь вне белого списка или повтор имени. */
    BAD_PATH,
    /** Первой записью идёт не `manifest.json`, либо `thumb.jpg` не второй. */
    BAD_ORDER,
    /** Манифест не разбирается или нарушает правила. */
    BAD_MANIFEST,
    /** `formatVersion` не та, что знает читатель. */
    UNSUPPORTED_VERSION,
    /** Записи архива и список `files` манифеста расходятся (лишний, недостающий файл, другой размер). */
    MANIFEST_MISMATCH,
    /** CRC32 или sha256 содержимого не совпали. */
    CHECKSUM_MISMATCH,
}

class InvalidPackageException(
    val reason: InvalidPackageReason,
    message: String,
) : Exception("$reason: $message")

/** Пределы читателя. Значения по умолчанию — из спеки. */
data class PackageLimits(
    val maxPackageBytes: Long = 1L shl 30,
    val maxManifestBytes: Int = 1 shl 20,
    val maxThumbnailBytes: Int = 1 shl 20,
    val maxEntries: Int = 256,
)

internal fun invalid(reason: InvalidPackageReason, message: String): Nothing =
    throw InvalidPackageException(reason, message)
