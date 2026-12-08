package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStatus
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportSource
import io.snapbug.sdk.SnapbugConnectionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReportsRuntimeTest {
    private val dir = newTempDir()
    private val inputs = Path(dir, "inputs").also { SystemFileSystem.createDirectories(it) }

    @AfterTest fun cleanup() = dir.deleteRecursively()

    /** Доставка «с packageAck»; [gate] подвешивает её, [fail] — временная неудача канала. */
    private class FakeTransport : PackageTransport {
        val calls = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        var fail = false
        /** Окончательный отказ десктопа (`packageReject` без повтора). */
        var reject = false
        override suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome {
            calls += reportId
            gate?.await()
            return when {
                fail -> DeliveryOutcome.Failed("channel closed")
                reject -> DeliveryOutcome.Rejected("too_large")
                else -> DeliveryOutcome.Delivered("t-$reportId")
            }
        }
    }

    /** Держит всё, что на него отправлено, до [release] — «медленное» открытие хранилища. */
    private class HeldDispatcher(private val inner: CoroutineDispatcher) : CoroutineDispatcher() {
        private val held = mutableListOf<Pair<CoroutineContext, Runnable>>()
        private var released = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (released) inner.dispatch(context, block) else held += context to block
        }

        fun release() {
            released = true
            val pending = held.toList()
            held.clear()
            pending.forEach { (context, block) -> inner.dispatch(context, block) }
        }
    }

    private class Harness(
        val scope: CoroutineScope,
        val store: ReportStore,
        val engine: ReportsEngine,
        val transport: FakeTransport,
        val connected: MutableStateFlow<Boolean>,
    )

    /**
     * Все диспетчеры — на планировщике теста (как в `ReportQueueTest`). Scope движка — свой,
     * на тестовом диспетчере, а не `backgroundScope`: `advanceUntilIdle` останавливается, как
     * только не остаётся задач переднего плана, и работу `backgroundScope` (коллекторы очереди,
     * её проходы) до конца не прогоняет — очередь в тестах не доходила до транспорта. Свой
     * scope не дочерний для теста: `runTest` не ждёт его вечных коллекторов, а [engineTest]
     * гасит его в конце.
     */
    private fun TestScope.harness(
        connected: Boolean = false,
        storeIo: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
    ): Harness {
        val io = StandardTestDispatcher(testScheduler)
        val scope = foregroundScope()
        val store = ReportStore(Path(dir, "reports"), io = storeIo)
        val transport = FakeTransport()
        val engine = ReportsEngine(store, ReportBuilder(store, io = io), ReportQueue(store, transport), scope, io = io)
        return Harness(scope, store, engine, transport, MutableStateFlow(connected))
    }

    /** Scope на планировщике теста, задачи которого `advanceUntilIdle` прогоняет; гасит вызывающий. */
    private fun TestScope.foregroundScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

    private fun engineTest(
        connected: Boolean = false,
        body: suspend TestScope.(Harness) -> Unit,
    ) = runTest {
        val h = harness(connected)
        try {
            body(h)
        } finally {
            h.scope.cancel()
        }
    }

    private fun draft(id: String, createdAt: Long = 1, screenshot: ByteArray? = null): ReportDraft = ReportDraft(
        reportId = id,
        createdAtMs = createdAt,
        source = ReportSource.ANDROID_SDK,
        screenshots = screenshot?.let { bytes ->
            listOf(DraftScreenshot(Path(inputs, "$id.jpg").apply { writeBytes(bytes) }))
        } ?: emptyList(),
        consentCategories = listOf(ReportDataCategory.SCREENSHOT.name),
        timelineJson = "[]",
    )

    private fun Harness.status(id: String): ReportStatus? =
        engine.listing.value?.reports?.firstOrNull { it.reportId == id }?.state?.status

    @Test
    fun `second start neither reopens the store nor resets the listing`() = engineTest(connected = true) { h ->
        h.transport.gate = CompletableDeferred()
        h.engine.start(h.connected)
        assertIs<BuildResult.Built>(h.engine.submit(draft("a")))
        advanceUntilIdle()
        assertEquals(ReportStatus.SENDING, h.store.state("a")?.status)

        h.engine.start(h.connected)
        advanceUntilIdle()
        // Повторный open() перевёл бы sending в pending.
        assertEquals(ReportStatus.SENDING, h.store.state("a")?.status)
        assertEquals(listOf("a"), h.engine.listing.value?.reports?.map { it.reportId })

        h.transport.gate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("a"), h.transport.calls)
    }

    @Test
    fun `submit waits until the store is open`() = runTest {
        val slowIo = HeldDispatcher(StandardTestDispatcher(testScheduler))
        val h = harness(storeIo = slowIo)
        try {
            h.engine.start(h.connected)
            val result = async { h.engine.submit(draft("a")) }
            advanceUntilIdle()
            assertFalse(result.isCompleted)
            // Сборка ещё не начиналась: пакета на диске нет.
            assertFalse(SystemFileSystem.exists(h.store.packagePath("a")))

            slowIo.release()
            advanceUntilIdle()
            assertIs<BuildResult.Built>(result.await())
            assertEquals(ReportStatus.PENDING, h.store.state("a")?.status)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun `submit while connected delivers and the listing shows sent`() = engineTest(connected = true) { h ->
        h.engine.start(h.connected)
        assertIs<BuildResult.Built>(h.engine.submit(draft("a")))
        advanceUntilIdle()
        assertEquals(listOf("a"), h.transport.calls)
        assertEquals(ReportStatus.SENT, h.status("a"))
    }

    @Test
    fun `submit while offline stays pending until the connection comes`() = engineTest(connected = false) { h ->
        h.engine.start(h.connected)
        assertIs<BuildResult.Built>(h.engine.submit(draft("a")))
        advanceUntilIdle()
        assertEquals(emptyList(), h.transport.calls)
        assertEquals(ReportStatus.PENDING, h.status("a"))

        h.connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a"), h.transport.calls)
        assertEquals(ReportStatus.SENT, h.status("a"))
    }

    @Test
    fun `resend while offline does nothing`() = engineTest(connected = false) { h ->
        h.engine.start(h.connected)
        h.engine.submit(draft("a"))
        advanceUntilIdle()
        assertFalse(h.engine.resend())
        advanceUntilIdle()
        assertEquals(emptyList(), h.transport.calls)
        assertEquals(ReportStatus.PENDING, h.status("a"))
    }

    @Test
    fun `resend while connected runs the queue again`() = engineTest(connected = true) { h ->
        h.transport.fail = true
        h.engine.start(h.connected)
        h.engine.submit(draft("a"))
        advanceUntilIdle()
        assertEquals(ReportStatus.PENDING, h.status("a"))
        // Сколько попыток было до кнопки, зависит от того, кто первым увидел отчёт: проход по
        // подключению или по добавлению. Важно, что кнопка добавляет ровно одну.
        val before = h.transport.calls.size
        assertTrue(before >= 1)

        h.transport.fail = false
        assertTrue(h.engine.resend())
        advanceUntilIdle()
        assertEquals(before + 1, h.transport.calls.size)
        assertEquals(ReportStatus.SENT, h.status("a"))
    }

    /**
     * Отвергнутый десктопом отчёт не уходит сам ни при переподключении, но «Отправить снова»
     * возвращает его в очередь.
     */
    @Test
    fun `resend delivers a report the desktop rejected`() = engineTest(connected = true) { h ->
        h.transport.reject = true
        h.engine.start(h.connected)
        h.engine.submit(draft("a"))
        advanceUntilIdle()
        assertEquals(listOf("a"), h.transport.calls)
        assertTrue(h.store.state("a")!!.rejected)

        h.connected.value = false
        advanceUntilIdle()
        h.connected.value = true
        advanceUntilIdle()
        assertEquals(listOf("a"), h.transport.calls)

        h.transport.reject = false
        assertTrue(h.engine.resend())
        advanceUntilIdle()
        assertEquals(listOf("a", "a"), h.transport.calls)
        assertEquals(ReportStatus.SENT, h.status("a"))
    }

    @Test
    fun `a report being sent cannot be deleted`() = engineTest(connected = true) { h ->
        h.transport.gate = CompletableDeferred()
        h.engine.start(h.connected)
        h.engine.submit(draft("a"))
        advanceUntilIdle()
        assertEquals(ReportStatus.SENDING, h.status("a"))

        assertFalse(h.engine.delete("a"))
        assertTrue(SystemFileSystem.exists(h.store.packagePath("a")))

        h.transport.gate?.complete(Unit)
        advanceUntilIdle()
        assertTrue(h.engine.delete("a"))
        assertFalse(SystemFileSystem.exists(h.store.packagePath("a")))
        assertEquals(emptyList(), h.engine.listing.value?.reports)
    }

    @Test
    fun `readEntry returns the bytes of a package entry`() = engineTest { h ->
        h.engine.start(h.connected)
        val shot = byteArrayOf(9, 8, 7, 6)
        h.engine.submit(draft("a", screenshot = shot))
        assertContentEquals(shot, h.engine.readEntry("a", PackagePaths.screenshot(0)))
        assertNull(h.engine.readEntry("a", PackagePaths.VIDEO))
        assertNull(h.engine.readEntry("missing", PackagePaths.screenshot(0)))
    }

    @Test
    fun `copyPackageForShare copies the whole package and refuses unknown reports`() = engineTest { h ->
        h.engine.start(h.connected)
        h.engine.submit(draft("a", screenshot = byteArrayOf(1, 2, 3)))
        val shareDir = Path(dir, "share")

        val copy = h.engine.copyPackageForShare("a", shareDir, "sb_a.zip")

        assertEquals(Path(shareDir, "sb_a.zip"), copy)
        assertContentEquals(h.store.packagePath("a").readBytes(), Path(shareDir, "sb_a.zip").readBytes())
        assertNull(h.engine.copyPackageForShare("missing", shareDir, "sb_missing.zip"))
    }

    @Test
    fun `listing follows submit and delete`() = engineTest { h ->
        h.engine.start(h.connected)
        h.engine.submit(draft("a", createdAt = 1))
        assertEquals(listOf("a"), h.engine.listing.value?.reports?.map { it.reportId })
        h.engine.submit(draft("b", createdAt = 2))
        assertEquals(listOf("b", "a"), h.engine.listing.value?.reports?.map { it.reportId })
        h.engine.delete("a")
        assertEquals(listOf("b"), h.engine.listing.value?.reports?.map { it.reportId })
    }

    @Test
    fun `connected flow waits for the instance and then follows its state`() = runTest {
        var instance: Any? = null
        val state = MutableStateFlow<SnapbugConnectionState>(SnapbugConnectionState.Disconnected)
        val seen = mutableListOf<Boolean>()
        val scope = foregroundScope()
        scope.launch {
            connectedFlowOf(current = { instance }, stateOf = { state }, pollIntervalMs = 1_000).collect { seen += it }
        }
        runCurrent()
        assertEquals(listOf(false), seen)

        instance = Any()
        state.value = SnapbugConnectionState.Connected(viaRelay = false)
        advanceTimeBy(1_001)
        assertEquals(listOf(false, true), seen)

        state.value = SnapbugConnectionState.Disconnected
        runCurrent()
        assertEquals(listOf(false, true, false), seen)
        scope.cancel()
    }

    @Test
    fun `connected flow stops polling once the instance is there`() = runTest {
        val instance = Any()
        var lookups = 0
        val state = MutableStateFlow<SnapbugConnectionState>(SnapbugConnectionState.Connected(viaRelay = true))
        val scope = foregroundScope()
        scope.launch {
            connectedFlowOf(current = { lookups++; instance }, stateOf = { state }, pollIntervalMs = 1_000).collect { }
        }
        runCurrent()
        val afterStart = lookups
        assertTrue(afterStart > 0)
        advanceTimeBy(60_000)
        assertEquals(afterStart, lookups)
        scope.cancel()
    }
}
