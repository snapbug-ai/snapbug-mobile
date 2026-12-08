// Методы передачи пакета у плагина закрыты `SnapbugMarker`: это внутренний протокол SDK,
// и этот файл — его единственный потребитель в модуле.
@file:OptIn(SnapbugMarker::class)

package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import io.snapbug.sdk.dsl.SnapbugMarker
import io.snapbug.sdk.plugins.debugfeedback.PackageResponse
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.random.Random

/** Канал к десктопу для одного протокола передачи пакета. */
internal interface PackageChannel {
    val responses: Flow<PackageResponse>
    suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String)
    /** [frame] уже с меткой `SBP1`. false — канал кадр не принял. */
    suspend fun sendFrame(frame: ByteArray): Boolean
    suspend fun end(reportId: String, transferId: String)
    /** Поколение транспорта: изменилось — кадры идут уже по другому соединению. */
    fun epoch(): Long
}

internal fun SnapbugDebugFeedbackPlugin.asPackageChannel(): PackageChannel = object : PackageChannel {
    override val responses: Flow<PackageResponse> get() = packageResponses
    override suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String) =
        sendPackageOffer(reportId, transferId, size, sha256)
    override suspend fun sendFrame(frame: ByteArray) = sendPackageFrame(frame)
    override suspend fun end(reportId: String, transferId: String) = sendPackageEnd(reportId, transferId)
    override fun epoch(): Long = packageTransportEpoch()
}

/**
 * `packageOffer` → `packageAccept{offset}` → чанки `SBP1` по 64 КБ → `packageEnd` → `packageAck`.
 * `packageReject{restart=true}` (overflow, checksum_mismatch, no_transfer) — один повтор с нуля;
 * исчерпанные повторы — [DeliveryOutcome.Failed]. `packageReject{restart=false}` — окончательный
 * отказ десктопа, [DeliveryOutcome.Rejected]: повторять этот пакет в том же проходе бессмысленно.
 *
 * Каждая попытка получает свой `transferId`, и ответы принимаются только с парой
 * (`reportId`, `transferId`) этой попытки: поздний ответ прошлой попытки (например,
 * `Reject(no_transfer)` на её `packageEnd`) новую не собьёт. На одну попытку десктоп шлёт
 * не больше одного терминального ответа (`Ack` или `Reject`), поэтому терминальный ответ,
 * пришедший посреди стрима (десктоп прервал приём — переполнение, ошибка записи), завершает
 * попытку сразу, без досылки кадров и `packageEnd`.
 *
 * Ответ на offer ждётся [replyTimeoutMs] плюс время, за которое десктоп хэширует уже принятый
 * префикс `.part` (до `size` байт) при [offerBytesPerSecond]; ответ на end — [replyTimeoutMs]
 * плюс время, за которое десктоп проверит и распакует пакет размера `size` при
 * [endBytesPerSecond]. Канал,
 * не принимающий кадр дольше [stallTimeoutMs] (включая зависание самого вызова
 * [PackageChannel.sendFrame], что на iOS-транспорте Ktor не гарантированно измеряется
 * очередью отправки), — неудача. Смена транспорта ([PackageChannel.epoch]) посреди попытки —
 * тоже неудача без повтора: следующий проход очереди продолжит передачу с offset, который
 * назовёт десктоп. Во всех случаях неудачи отчёт остаётся `pending`.
 */
internal class ProtocolPackageTransport(
    private val channel: PackageChannel,
    private val fs: FileSystem = SystemFileSystem,
    private val replyTimeoutMs: Long = 30_000,
    private val stallTimeoutMs: Long = 10_000,
    private val endBytesPerSecond: Long = END_BYTES_PER_SECOND,
    private val offerBytesPerSecond: Long = OFFER_BYTES_PER_SECOND,
    private val newTransferId: () -> String = { randomTransferId() },
) : PackageTransport {

    init {
        require(endBytesPerSecond > 0) { "endBytesPerSecond must be positive" }
        require(offerBytesPerSecond > 0) { "offerBytesPerSecond must be positive" }
    }

    private sealed interface Attempt {
        class Done(val outcome: DeliveryOutcome) : Attempt
        class Restart(val reason: String) : Attempt
    }

    override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome {
        var lastReason = ""
        repeat(MAX_ATTEMPTS) {
            when (val attempt = attemptOnce(reportId, pkg, size, sha256)) {
                is Attempt.Done -> return attempt.outcome
                is Attempt.Restart -> lastReason = attempt.reason
            }
        }
        return DeliveryOutcome.Failed(lastReason)
    }

    private suspend fun attemptOnce(reportId: String, pkg: Path, size: Long, sha256: String): Attempt = coroutineScope {
        val transferId = newTransferId()
        val replies = Channel<PackageResponse>(Channel.UNLIMITED)
        // UNDISPATCHED: подписка оформлена до отправки offer, ответ не проскочит мимо.
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            channel.responses
                .filter { it.reportId == reportId && it.transferId == transferId }
                .collect { replies.send(it) }
        }
        try {
            // Поколение транспорта до offer: offer и все кадры этой попытки обязаны уйти по
            // одному соединению — иначе десктоп увидит чанки с чужого источника и отбросит их.
            val epoch = channel.epoch()
            // channel.offer/end может бросить (нет соединения) — исключение уходит наружу
            // (ReportQueue.flush уже переводит его в DeliveryOutcome.Failed), но listener
            // всё равно должен быть снят: он в finally этого блока.
            channel.offer(reportId, transferId, size, sha256)
            when (val first = withTimeoutOrNull(offerReplyTimeoutMs(size)) { replies.receive() }) {
                null -> Attempt.Done(DeliveryOutcome.Failed("no reply to packageOffer"))
                is PackageResponse.Ack -> Attempt.Done(DeliveryOutcome.Delivered(first.taskId))
                is PackageResponse.Reject -> reject(first)
                is PackageResponse.Accept -> {
                    if (first.offset !in 0..size) {
                        return@coroutineScope Attempt.Done(DeliveryOutcome.Failed("bad offset ${first.offset}"))
                    }
                    stream(pkg, first.offset, epoch, replies)?.let { return@coroutineScope it }
                    // Последняя проверка перед end: ответ, пришедший после последнего кадра,
                    // и смена транспорта, случившаяся на нём.
                    replies.tryReceive().getOrNull()?.let { return@coroutineScope midStream(it) }
                    if (channel.epoch() != epoch) return@coroutineScope transportChanged()
                    channel.end(reportId, transferId)
                    when (val last = withTimeoutOrNull(endReplyTimeoutMs(size)) { replies.receive() }) {
                        null -> Attempt.Done(DeliveryOutcome.Failed("no reply to packageEnd"))
                        is PackageResponse.Ack -> Attempt.Done(DeliveryOutcome.Delivered(last.taskId))
                        is PackageResponse.Reject -> reject(last)
                        is PackageResponse.Accept -> Attempt.Done(DeliveryOutcome.Failed("unexpected packageAccept"))
                    }
                }
            }
        } finally {
            listener.cancel()
        }
    }

    /**
     * Ответ на `packageEnd` приходит после проверки и распаковки пакета на десктопе, а это время
     * растёт с размером: к базовому [replyTimeoutMs] добавляется `size / endBytesPerSecond` секунд.
     */
    private fun endReplyTimeoutMs(size: Long): Long = replyTimeoutMs + size * 1000 / endBytesPerSecond

    /**
     * Перед `packageAccept` десктоп хэширует уже принятый префикс `.part`, чтобы назвать offset
     * докачки; префикс может быть почти всем пакетом, поэтому к [replyTimeoutMs] добавляется
     * `size / offerBytesPerSecond` секунд.
     */
    private fun offerReplyTimeoutMs(size: Long): Long = replyTimeoutMs + size * 1000 / offerBytesPerSecond

    /** restart=true — повтор с нуля; restart=false — окончательный отказ, [DeliveryOutcome.Rejected]. */
    private fun reject(response: PackageResponse.Reject): Attempt =
        if (response.restart) Attempt.Restart(response.reason) else Attempt.Done(DeliveryOutcome.Rejected(response.reason))

    /** Ответ, пришедший до `packageEnd`: десктоп прервал приём или ответил не по протоколу. */
    private fun midStream(response: PackageResponse): Attempt = when (response) {
        is PackageResponse.Reject -> reject(response)
        is PackageResponse.Ack -> Attempt.Done(DeliveryOutcome.Delivered(response.taskId))
        is PackageResponse.Accept -> Attempt.Done(DeliveryOutcome.Failed("unexpected packageAccept"))
    }

    private fun transportChanged(): Attempt = Attempt.Done(DeliveryOutcome.Failed(TRANSPORT_CHANGED))

    /**
     * Шлёт пакет с [offset]. null — все кадры приняты каналом; иначе — итог попытки, прервавшей
     * стрим: терминальный ответ десктопа, смена транспорта или зависший канал.
     */
    private suspend fun stream(
        pkg: Path,
        offset: Long,
        epoch: Long,
        replies: Channel<PackageResponse>,
    ): Attempt? {
        fs.source(pkg).buffered().use { src ->
            src.skip(offset)
            val buffer = ByteArray(CHUNK_BYTES)
            while (true) {
                // Даём слушателю ответов переслать то, что уже пришло: без этой точки
                // приостановки канал, принимающий кадры без ожидания, не пустил бы его до
                // конца стрима, и отказ десктопа был бы замечен только после packageEnd.
                yield()
                replies.tryReceive().getOrNull()?.let { return midStream(it) }
                if (channel.epoch() != epoch) return transportChanged()
                val n = src.readAtMostTo(buffer, 0, buffer.size)
                if (n <= 0) return null
                val frame = ByteArray(MAGIC.size + n)
                MAGIC.copyInto(frame)
                buffer.copyInto(frame, MAGIC.size, 0, n)
                if (!sendWithRetry(frame, epoch)) {
                    return if (channel.epoch() != epoch) {
                        transportChanged()
                    } else {
                        Attempt.Done(DeliveryOutcome.Failed("channel stalled"))
                    }
                }
            }
        }
    }

    /**
     * Отказ (`sendFrame` вернул false) — повтор через [RETRY_DELAY_MS], пока транспорт тот же
     * (при смене поколения повторять бессмысленно: кадр ушёл бы по другому соединению). Зависший
     * вызов (на iOS очередь отправки Ktor не измеряется, кадр может не вернуться никогда) — весь
     * цикл повторов целиком ограничен одним [withTimeoutOrNull] на [stallTimeoutMs]; `null`
     * (обрыв по таймауту) считается тем же отказом «канал завис».
     *
     * Один общий таймаут на весь цикл, а не счётчик реального времени вокруг него: сравнение
     * `TimeSource.Monotonic.markNow().elapsedNow()` идёт настенными часами, а `delay` между
     * повторами в `runTest` — виртуальным временем того же теста; настенное время внутри теста
     * почти не движется, и такое сравнение никогда не сработало бы — тест завис бы. У
     * `withTimeoutOrNull` этой гонки нет: он планирует отмену через тот же диспетчер/виртуальные
     * часы, что и `delay`, поэтому и повторные отказы, и зависший вызов укладываются в один и тот
     * же бюджет ожидания одного кадра — не больше [stallTimeoutMs] суммарно.
     */
    private suspend fun sendWithRetry(frame: ByteArray, epoch: Long): Boolean =
        withTimeoutOrNull(stallTimeoutMs) {
            while (!channel.sendFrame(frame)) {
                if (channel.epoch() != epoch) return@withTimeoutOrNull false
                delay(RETRY_DELAY_MS)
            }
            true
        } ?: false

    internal companion object {
        const val MAX_ATTEMPTS = 2
        const val CHUNK_BYTES = 64 * 1024
        const val RETRY_DELAY_MS = 20L
        /** Скорость, с которой десктоп проверяет и распаковывает пакет, для таймаута ответа на end: 20 МиБ/с. */
        const val END_BYTES_PER_SECOND: Long = 20L * 1024 * 1024
        /** Скорость, с которой десктоп хэширует префикс `.part` до `packageAccept`, для таймаута ответа на offer: 100 МиБ/с. */
        const val OFFER_BYTES_PER_SECOND: Long = 100L * 1024 * 1024
        const val TRANSPORT_CHANGED = "transport changed"
        val MAGIC = "SBP1".encodeToByteArray()
        private val TRANSFER_ID_ALPHABET = "0123456789abcdef".toCharArray()

        /**
         * Идентификатор попытки передачи: 16 случайных байт в hex (32 символа, укладывается в
         * `[A-Za-z0-9_-]{8,64}`). Нужна только уникальность между попытками, не секретность.
         */
        fun randomTransferId(): String {
            val bytes = Random.Default.nextBytes(16)
            val chars = CharArray(bytes.size * 2)
            bytes.forEachIndexed { i, b ->
                val v = b.toInt() and 0xFF
                chars[i * 2] = TRANSFER_ID_ALPHABET[v ushr 4]
                chars[i * 2 + 1] = TRANSFER_ID_ALPHABET[v and 0x0F]
            }
            return chars.concatToString()
        }
    }
}
