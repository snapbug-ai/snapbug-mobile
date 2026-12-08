package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.sdk.plugins.debugfeedback.PackageResponse
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProtocolPackageTransportTest {
    private val dir = newTempDir()
    // 150 000 байт = три кадра: 65 536 + 65 536 + 18 928.
    private val bytes = ByteArray(150_000) { (it % 253).toByte() }
    private val pkg = Path(dir, "r1.snapbug").apply { writeBytes(bytes) }

    @AfterTest fun cleanup() = dir.deleteRecursively()

    /** Одна попытка передачи, как её видит десктоп; ответы на неё повторяют оба идентификатора. */
    private data class Transfer(val reportId: String, val transferId: String) {
        fun accept(offset: Long = 0) = PackageResponse.Accept(reportId, transferId, offset)
        fun ack(taskId: String) = PackageResponse.Ack(reportId, transferId, taskId)
        fun reject(reason: String, restart: Boolean) = PackageResponse.Reject(reportId, transferId, reason, restart)
    }

    /**
     * Десктоп в памяти: на offer отвечает [onOffer], копит чанки, на end — [onEnd] (null — молчит).
     * [acceptFrame] получает номер кадра среди всех попыток и может сам выпустить ответ посреди стрима.
     */
    private class FakeDesktop(
        val onOffer: FakeDesktop.(Transfer) -> PackageResponse?,
        val onEnd: FakeDesktop.(Transfer) -> PackageResponse?,
        val acceptFrame: FakeDesktop.(Int) -> Boolean = { true },
    ) : PackageChannel {
        override val responses = MutableSharedFlow<PackageResponse>(extraBufferCapacity = 16)
        val received = mutableListOf<Byte>()
        val offers = mutableListOf<Transfer>()
        val ends = mutableListOf<Transfer>()
        var frames = 0
        var epochValue = 0L
        val current: Transfer get() = offers.last()

        override suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String) {
            val transfer = Transfer(reportId, transferId)
            offers += transfer
            onOffer(transfer)?.let { responses.emit(it) }
        }
        override suspend fun sendFrame(frame: ByteArray): Boolean {
            if (!acceptFrame(frames++)) return false
            check(frame.copyOfRange(0, 4).decodeToString() == "SBP1")
            check(frame.size - 4 <= 65_536)
            received += frame.copyOfRange(4, frame.size).toList()
            return true
        }
        override suspend fun end(reportId: String, transferId: String) {
            val transfer = Transfer(reportId, transferId)
            ends += transfer
            onEnd(transfer)?.let { responses.emit(it) }
        }
        override fun epoch(): Long = epochValue
    }

    private fun transport(channel: PackageChannel) = ProtocolPackageTransport(channel, replyTimeoutMs = 1_000, stallTimeoutMs = 200)

    @Test
    fun `accept from zero streams the whole package and returns the task id`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.ack("t1") })
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(outcome).taskId)
        assertContentEquals(bytes, desktop.received.toByteArray())
        assertEquals(desktop.offers.single(), desktop.ends.single())
    }

    @Test
    fun `accept with offset sends only the rest`() = runTest {
        val desktop = FakeDesktop({ it.accept(100_000) }, { it.ack("t1") })
        transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertContentEquals(bytes.copyOfRange(100_000, bytes.size), desktop.received.toByteArray())
    }

    @Test
    fun `ack on offer sends no bytes`() = runTest {
        val desktop = FakeDesktop({ it.ack("t1") }, { error("no end expected") })
        assertIs<DeliveryOutcome.Delivered>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha"))
        assertEquals(0, desktop.received.size)
    }

    @Test
    fun `reject with restart retries once from zero with a new transfer id`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { if (ends.size == 1) it.reject("checksum_mismatch", restart = true) else it.ack("t1") },
        )
        assertIs<DeliveryOutcome.Delivered>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha"))
        assertEquals(2, desktop.offers.size)
        assertNotEquals(desktop.offers[0].transferId, desktop.offers[1].transferId)
    }

    @Test
    fun `transfer ids fit the protocol pattern`() = runTest {
        val pattern = Regex("[A-Za-z0-9_-]{8,64}")
        val desktop = FakeDesktop({ it.accept(0) }, { it.reject("checksum_mismatch", restart = true) })
        transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        for (offer in desktop.offers) {
            assertTrue(pattern.matches(offer.transferId), "transferId ${offer.transferId} не по протоколу")
        }
    }

    @Test
    fun `second restart reject fails`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.reject("checksum_mismatch", restart = true) })
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("checksum_mismatch", assertIs<DeliveryOutcome.Failed>(outcome).error)
        assertEquals(2, desktop.offers.size)
    }

    @Test
    fun `reject without restart on offer is a final rejection`() = runTest {
        val desktop = FakeDesktop({ it.reject("too_large", restart = false) }, { error("no end") })
        assertEquals("too_large", assertIs<DeliveryOutcome.Rejected>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")).reason)
        assertEquals(1, desktop.offers.size)
    }

    @Test
    fun `reject without restart on end is a final rejection`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.reject("report_id_mismatch", restart = false) })
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("report_id_mismatch", assertIs<DeliveryOutcome.Rejected>(outcome).reason)
        assertEquals(1, desktop.offers.size, "окончательный отказ не повторяется")
    }

    @Test
    fun `no reply to offer times out as failure`() = runTest {
        val silent = object : PackageChannel {
            override val responses = MutableSharedFlow<PackageResponse>()
            override suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String) = Unit
            override suspend fun sendFrame(frame: ByteArray) = true
            override suspend fun end(reportId: String, transferId: String) = Unit
            override fun epoch(): Long = 0L
        }
        assertIs<DeliveryOutcome.Failed>(transport(silent).deliver("r1", pkg, bytes.size.toLong(), "sha"))
    }

    @Test
    fun `a channel that refuses frames for too long fails`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.ack("t1") }, acceptFrame = { false })
        assertIs<DeliveryOutcome.Failed>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha"))
    }

    @Test
    fun `a briefly refused frame is retried`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.ack("t1") }, acceptFrame = { it != 1 })
        assertIs<DeliveryOutcome.Delivered>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha"))
        assertContentEquals(bytes, desktop.received.toByteArray())
    }

    @Test
    fun `responses for another report are ignored`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.ack("t1") })
        desktop.responses.tryEmit(PackageResponse.Ack("other", "x0000000", "x"))
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")).taskId)
    }

    /**
     * Десктоп прервал приём посреди стрима (переполнение) и ответил на это единственным
     * терминальным ответом. Досылать кадры и `packageEnd` бессмысленно: он их молча отбросит.
     */
    @Test
    fun `reject in the middle of the stream stops sending`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { error("no end expected after a terminal reply") },
            acceptFrame = { index ->
                if (index == 1) responses.tryEmit(current.reject("io_error", restart = false))
                true
            },
        )
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("io_error", assertIs<DeliveryOutcome.Rejected>(outcome).reason)
        assertEquals(2, desktop.frames, "после отказа не должно уходить ни одного кадра")
        assertTrue(desktop.ends.isEmpty())
    }

    @Test
    fun `ack in the middle of the stream means delivered`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { error("no end expected after a terminal reply") },
            acceptFrame = { index ->
                if (index == 0) responses.tryEmit(current.ack("t1"))
                true
            },
        )
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")).taskId)
        assertEquals(1, desktop.frames)
    }

    @Test
    fun `accept in the middle of the stream fails the attempt`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { error("no end expected") },
            acceptFrame = { index ->
                if (index == 0) responses.tryEmit(current.accept(0))
                true
            },
        )
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("unexpected packageAccept", assertIs<DeliveryOutcome.Failed>(outcome).error)
    }

    /**
     * Старая попытка оборвана посреди стрима отказом с restart; её поздний ответ
     * (`Reject(no_transfer)` — как если бы десктоп ответил на её `packageEnd`) приходит, когда
     * уже идёт новая попытка. Он относится к чужому `transferId` и новую попытку не собьёт.
     * Без фильтра по `transferId` он был бы принят за ответ на новый offer и исчерпал бы повторы.
     */
    @Test
    fun `late reply of a previous attempt does not affect the new one`() = runTest {
        val desktop = FakeDesktop(
            onOffer = { transfer ->
                if (offers.size == 2) responses.tryEmit(offers[0].reject("no_transfer", restart = true))
                transfer.accept(0)
            },
            onEnd = { it.ack("t1") },
            acceptFrame = { index ->
                if (index == 0) responses.tryEmit(current.reject("overflow", restart = true))
                true
            },
        )
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(outcome).taskId)
        assertEquals(2, desktop.offers.size)
        assertNotEquals(desktop.offers[0].transferId, desktop.offers[1].transferId)
        assertEquals(listOf(desktop.offers[1]), desktop.ends)
    }

    @Test
    fun `transport change in the middle of the stream fails without restart`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { error("no end expected on a new transport") },
            acceptFrame = { index ->
                if (index == 0) epochValue++
                true
            },
        )
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals(ProtocolPackageTransport.TRANSPORT_CHANGED, assertIs<DeliveryOutcome.Failed>(outcome).error)
        assertEquals(1, desktop.frames)
        assertEquals(1, desktop.offers.size, "смена транспорта — не повод начинать с нуля")
        assertTrue(desktop.ends.isEmpty())
    }

    @Test
    fun `refused frame after transport change is not retried`() = runTest {
        val desktop = FakeDesktop(
            { it.accept(0) },
            { error("no end expected on a new transport") },
            acceptFrame = {
                epochValue++
                false
            },
        )
        val outcome = transport(desktop).deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals(ProtocolPackageTransport.TRANSPORT_CHANGED, assertIs<DeliveryOutcome.Failed>(outcome).error)
        assertEquals(1, desktop.frames, "кадр по другому соединению повторять нельзя")
    }

    /** 150 000 байт при 100 000 байт/с — к таймауту ответа на end добавляются 1,5 с: всего 2,5 с. */
    @Test
    fun `end reply timeout grows with package size`() = runTest {
        val scope = this
        val desktop = FakeDesktop(
            { it.accept(0) },
            { transfer ->
                scope.launch {
                    delay(2_000)
                    responses.emit(transfer.ack("t1"))
                }
                null
            },
        )
        val transport = ProtocolPackageTransport(desktop, replyTimeoutMs = 1_000, stallTimeoutMs = 200, endBytesPerSecond = 100_000)
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(transport.deliver("r1", pkg, bytes.size.toLong(), "sha")).taskId)
    }

    @Test
    fun `end reply later than the size budget fails`() = runTest {
        val scope = this
        val desktop = FakeDesktop(
            { it.accept(0) },
            { transfer ->
                scope.launch {
                    delay(2_000)
                    responses.emit(transfer.ack("t1"))
                }
                null
            },
        )
        // 150 000 байт при 1 000 000 байт/с — всего 1,15 с, ответ через 2 с опаздывает.
        val transport = ProtocolPackageTransport(desktop, replyTimeoutMs = 1_000, stallTimeoutMs = 200, endBytesPerSecond = 1_000_000)
        val outcome = transport.deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("no reply to packageEnd", assertIs<DeliveryOutcome.Failed>(outcome).error)
    }

    /** 150 000 байт при 100 000 байт/с — к таймауту ответа на offer добавляются 1,5 с: всего 2,5 с. */
    @Test
    fun `offer reply timeout grows with package size`() = runTest {
        val scope = this
        val desktop = FakeDesktop(
            { transfer ->
                scope.launch {
                    delay(2_000)
                    responses.emit(transfer.accept(0))
                }
                null
            },
            { it.ack("t1") },
        )
        val transport = ProtocolPackageTransport(desktop, replyTimeoutMs = 1_000, stallTimeoutMs = 200, offerBytesPerSecond = 100_000)
        assertEquals("t1", assertIs<DeliveryOutcome.Delivered>(transport.deliver("r1", pkg, bytes.size.toLong(), "sha")).taskId)
    }

    @Test
    fun `offer reply later than the size budget fails`() = runTest {
        val scope = this
        val desktop = FakeDesktop(
            { transfer ->
                scope.launch {
                    delay(2_000)
                    responses.emit(transfer.accept(0))
                }
                null
            },
            { error("no end expected after an offer timeout") },
        )
        // 150 000 байт при 1 000 000 байт/с — всего 1,15 с, ответ через 2 с опаздывает.
        val transport = ProtocolPackageTransport(desktop, replyTimeoutMs = 1_000, stallTimeoutMs = 200, offerBytesPerSecond = 1_000_000)
        val outcome = transport.deliver("r1", pkg, bytes.size.toLong(), "sha")
        assertEquals("no reply to packageOffer", assertIs<DeliveryOutcome.Failed>(outcome).error)
    }

    /**
     * На iOS-транспорте отправка кадра идёт через Ktor, и очередь отправки не измеряется:
     * зависший вызов [PackageChannel.sendFrame] не вернётся никогда. `stallTimeoutMs` должен
     * обрывать именно такое зависание, а не только явный отказ (false).
     */
    @Test
    fun `a channel whose sendFrame hangs forever fails`() = runTest {
        val desktop = FakeDesktop({ it.accept(0) }, { it.ack("t1") })
        val hanging = object : PackageChannel by desktop {
            override suspend fun sendFrame(frame: ByteArray): Boolean = awaitCancellation()
        }
        assertIs<DeliveryOutcome.Failed>(transport(hanging).deliver("r1", pkg, bytes.size.toLong(), "sha"))
    }

    /**
     * `offer`/`end` без соединения бросают — ProtocolPackageTransport не должен глушить это
     * исключение (его в Failed превращает уже ReportQueue.flush), но обязан снять listener
     * ответов, а не оставить его висящим — иначе выброс наружу тут же завис бы сам.
     */
    @Test
    fun `offer failure propagates instead of being swallowed`() = runTest {
        val desktop = FakeDesktop({ it.ack("unused") }, { error("no end expected") })
        val failing = object : PackageChannel by desktop {
            override suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String): Unit =
                throw IllegalStateException("no connection")
        }
        val thrown = assertFailsWith<IllegalStateException> {
            transport(failing).deliver("r1", pkg, bytes.size.toLong(), "sha")
        }
        assertEquals("no connection", thrown.message)
    }
}
