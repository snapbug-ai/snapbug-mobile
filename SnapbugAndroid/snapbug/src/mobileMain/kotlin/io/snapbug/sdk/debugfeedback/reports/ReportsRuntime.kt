package io.snapbug.sdk.debugfeedback.reports

import io.snapbug.reportcore.DeliveryOutcome
import io.snapbug.reportcore.PackageTransport
import io.snapbug.reportcore.ReportListing
import io.snapbug.reportcore.ReportQueue
import io.snapbug.reportcore.ReportStore
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.random.Random

/**
 * Хранилище, сборщик и очередь пакетов одного процесса, собранные вместе.
 *
 * Инварианты:
 * - [ReportStore.open] — ровно один раз ([start] идемпотентен), и все остальные методы
 *   дожидаются его первым шагом. Методы, вызванные до [start], ждут его.
 * - `sending`/`sent` пишет только [ReportQueue]; здесь их не трогают.
 * - Отчёт в `sending` не удаляется ([delete] → `false`).
 * - «Отправить снова» ([resend]) — только проход очереди и только при подключении; отвергнутые
 *   десктопом отчёты он возвращает в очередь ([ReportStore.clearRejected]), автоматический
 *   проход по подключению их не берёт.
 *
 * [listing] перечитывается после открытия, [submit], [delete] и каждого изменения состояния,
 * которое делает очередь ([ReportQueue.stateChanges]).
 */
@OptIn(ExperimentalAtomicApi::class)
internal class ReportsEngine(
    private val store: ReportStore,
    private val builder: ReportBuilder,
    private val queue: ReportQueue,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val fs: FileSystem = SystemFileSystem,
) {
    private val started = AtomicInt(0)

    /** Итог [ReportStore.open]: провал открытия отдаётся каждому ожидающему, а не роняет scope. */
    private val opened = CompletableDeferred<Result<Unit>>()

    /**
     * Последнее значение подключения. Своя копия, а не флаг очереди: коллектор очереди занят,
     * пока идёт проход, и отключение посреди прохода увидел бы только после него.
     */
    private val connectedNow = MutableStateFlow(false)

    /** Перечитывание под мьютексом: более позднее чтение хранилища всегда пишется последним. */
    private val refreshMutex = Mutex()

    private val _listing = MutableStateFlow<ReportListing?>(null)

    /** Последний список; `null` — хранилище ещё не открыто (или не открылось). */
    val listing: StateFlow<ReportListing?> = _listing.asStateFlow()

    /** Открывает хранилище (один раз) и запускает очередь по [connected]. Идемпотентен. */
    fun start(connected: Flow<Boolean>) {
        if (!started.compareAndSet(0, 1)) return
        scope.launch { connected.collect { connectedNow.value = it } }
        scope.launch {
            val result = runCatching { store.open() }
            opened.complete(result)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                if (failure is CancellationException) throw failure
                SnapbugLogger.logError("$TAG: ReportStore.open failed", failure)
                return@launch
            }
            // Очередь — только после открытия: иначе она прочитала бы неоткрытое хранилище.
            queue.launchIn(scope, connectedNow)
            // StateFlow отдаёт текущее значение сразу — это и есть первое чтение после открытия.
            queue.stateChanges.collect { refresh() }
        }
    }

    suspend fun submit(draft: ReportDraft): BuildResult {
        try {
            awaitOpened()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return BuildResult.Failed(e.message ?: "report store is not available", e)
        }
        val result = builder.build(draft)
        if (result is BuildResult.Built) {
            refresh()
            queue.onReportAdded(scope)
        }
        return result
    }

    /**
     * Только при подключении; иначе no-op и `false`. Отчёты уже `pending` — пересборки нет.
     * Снимает с отвергнутых десктопом признак [ReportState.rejected] (под мьютексом хранилища)
     * и запускает проход: если проход уже идёт, он повторится и увидит их. С [reportId] признак
     * снимается только с этого отчёта: кнопка на одной строке не должна гнать через relay все
     * отвергнутые пакеты разом.
     */
    fun resend(reportId: String? = null): Boolean {
        if (!connectedNow.value) return false
        scope.launch {
            try {
                awaitOpened()
                store.clearRejected(reportId)
                queue.flush()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SnapbugLogger.logError("$TAG: resend failed", e)
            }
        }
        return true
    }

    /** `false`, если отчёт сейчас `sending` (или хранилище недоступно). Неизвестный id — `true`. */
    suspend fun delete(reportId: String): Boolean {
        val deleted = try {
            awaitOpened()
            store.deleteUnlessSending(reportId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SnapbugLogger.logError("$TAG: delete $reportId failed", e)
            false
        }
        if (deleted) refresh()
        return deleted
    }

    /**
     * Байты записи пакета (например `screenshots/0.jpg`) или `null`: нет такого отчёта, нет
     * такой записи, пакет не читается. У читателя пакета нет чтения одной записи, поэтому пакет
     * проверяется и распаковывается во временный каталог, который удаляется в любом случае.
     */
    suspend fun readEntry(reportId: String, packagePath: String): ByteArray? = try {
        awaitOpened()
        if (store.state(reportId) == null) {
            null
        } else {
            withContext(io) { extractEntry(store.packagePath(reportId), packagePath) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SnapbugLogger.logError("$TAG: read $packagePath of $reportId failed", e)
        null
    }

    /**
     * Копия пакета `<reportId>.snapbug` в [shareDir]/[fileName] для системного «Поделиться» ([copyForShare]:
     * потоково, прежние копии удаляются) или `null`: нет такого отчёта, он помечен повреждённым,
     * копирование не удалось (нет места). Наружу отдаётся копия, а не сам пакет: очередь может
     * удалить его после доставки, пока получатель ещё читает. Отчёт в `sending` копировать можно —
     * пакет неизменяем, а открытый на чтение файл переживает удаление.
     */
    suspend fun copyPackageForShare(reportId: String, shareDir: Path, fileName: String): Path? = try {
        awaitOpened()
        val state = store.state(reportId)
        if (state == null || state.corrupt) {
            null
        } else {
            val pkg = store.packagePath(reportId)
            withContext(io) { copyForShare(fs, pkg, shareDir, fileName, expectedSize = state.size) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SnapbugLogger.logError("$TAG: copy of $reportId for share failed", e)
        null
    }

    /** Перечитывает список. Ошибки хранилища — в лог, [listing] остаётся прежним. */
    suspend fun refresh() {
        try {
            awaitOpened()
            refreshMutex.withLock { _listing.value = store.list() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SnapbugLogger.logError("$TAG: refresh failed", e)
        }
    }

    private suspend fun awaitOpened() {
        opened.await().getOrThrow()
    }

    private fun extractEntry(pkg: Path, entryPath: String): ByteArray? {
        val reader = ReportPackageReader(fs)
        // Записи нет в манифесте — распаковывать весь пакет (с видео) ради отказа незачем.
        if (reader.readManifest(pkg).files.none { it.path == entryPath }) return null
        val tempDir = Path(SystemTemporaryDirectory, "snapbug-entry-${Random.nextLong().toULong().toString(16)}")
        fs.createDirectories(tempDir, mustCreate = true)
        try {
            reader.extract(pkg, tempDir) { flatName(it) }
            val file = Path(tempDir, flatName(entryPath))
            if (!fs.exists(file)) return null
            return fs.source(file).buffered().use { it.readByteArray() }
        } finally {
            runCatching {
                fs.list(tempDir).forEach { fs.delete(it, mustExist = false) }
                fs.delete(tempDir, mustExist = false)
            }
        }
    }

    private fun flatName(path: String): String = path.replace('/', '_')

    private companion object {
        const val TAG = "ReportsEngine"
    }
}

/**
 * Процессный синглтон над [ReportsEngine] с реальными зависимостями: хранилище в
 * [reportStoreDir], доставка — протокол пакета через плагин debug-feedback текущего
 * `Snapbug.instance`.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object ReportsRuntime {

    private const val TAG = "ReportsRuntime"

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> SnapbugLogger.logError(TAG, e) },
    )

    private val engineRef = AtomicReference<ReportsEngine?>(null)

    private val _engineState = MutableStateFlow<ReportsEngine?>(null)

    /**
     * Запущенный движок или `null` — для экранов: SDK может стартовать уже после того, как
     * экран открыт, и экран должен это увидеть, а не запомнить «не запущено» навсегда.
     */
    val engineState: StateFlow<ReportsEngine?> = _engineState.asStateFlow()

    /** Плагин ищется на каждую доставку: `Snapbug.instance` появляется позже и может смениться. */
    private val transport = PackageTransport { reportId, pkg, size, sha256 ->
        val plugin = Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class)
            ?: return@PackageTransport DeliveryOutcome.Failed("not connected")
        ProtocolPackageTransport(plugin.asPackageChannel()).deliver(reportId, pkg, size, sha256)
    }

    /**
     * Создаёт хранилище, сборщик и очередь и запускает их. Повторный вызов ничего не делает —
     * в том числе с другой конфигурацией: лимит [DebugFeedbackConfig.maxReportStorageBytes]
     * берётся из первого вызова и до конца процесса не меняется. Каталог хранилища
     * недоступен (Android: не вызван `initFileSystem`) — ошибка в лог, среда не запущена
     * ([isStarted] остаётся `false`), приложение-хозяин не падает.
     */
    fun start(config: DebugFeedbackConfig) {
        if (engineRef.load() != null) return
        // Каталог старого пути отчётов — один раз на процесс и на фоне; не зависит от того,
        // поднимется ли хранилище ниже.
        LegacyReportsCleanup.runOnce(scope)
        val store = try {
            ReportStore(reportStoreDir(), maxBytes = config.maxReportStorageBytes)
        } catch (e: Exception) {
            SnapbugLogger.logError("$TAG: report store directory is not available", e)
            return
        }
        val queue = ReportQueue(store, transport, log = { message, throwable -> SnapbugLogger.logError(message, throwable) })
        val engine = ReportsEngine(store, ReportBuilder(store), queue, scope)
        // Два одновременных start(): побеждает один, второй движок не запускается и забывается
        // (его конструкторы ничего не открывают и не пишут).
        if (engineRef.compareAndSet(null, engine)) {
            engine.start(connected)
            _engineState.value = engine
        }
    }

    /** Бросает [IllegalStateException] до [start]. */
    val engine: ReportsEngine
        get() = engineRef.load() ?: throw IllegalStateException("ReportsRuntime.start() was not called")

    val isStarted: Boolean get() = engineRef.load() != null

    /** Только для тестов: подставить движок (или `null` — вернуть «не запущено»). */
    internal fun installForTest(engine: ReportsEngine?) {
        engineRef.store(engine)
        _engineState.value = engine
    }

    /**
     * Состояние подключения текущего `Snapbug.instance` — для экранов (точка в шапке): следует за
     * сменой экземпляра SDK так же, как поток, по которому работает очередь, а не запоминает
     * экземпляр, бывший при открытии экрана. Холодный: каждый подписчик опрашивает сам; один
     * объект на процесс, так что `collectAsState` в Compose не переподписывается на каждой
     * рекомпозиции.
     */
    val connectionState: Flow<SnapbugConnectionState> =
        connectionStateFlowOf(current = { Snapbug.instance }, stateOf = { it.connectionState })

    /** «Подключено ли» — тот же поток, по которому очередь решает, когда отправлять. */
    val connected: Flow<Boolean> =
        connectedFlowOf(current = { Snapbug.instance }, stateOf = { it.connectionState })
}

/**
 * Состояние подключения текущего экземпляра SDK. Пока экземпляра нет — [SnapbugConnectionState.Disconnected]
 * и проверка раз в [pollIntervalMs]; после его появления опроса нет: поток следует за его
 * `connectionState`. Отдельного потока «экземпляр появился» в `snapbug` нет, поэтому до
 * появления — опрос. Смена экземпляра (повторный `startSnapbug`) замечается на следующем
 * изменении состояния старого — без постоянного опроса.
 */
internal fun <T : Any> connectionStateFlowOf(
    current: () -> T?,
    stateOf: (T) -> Flow<SnapbugConnectionState>,
    pollIntervalMs: Long = 1_000,
): Flow<SnapbugConnectionState> = flow {
    while (true) {
        val instance = current()
        if (instance == null) {
            emit(SnapbugConnectionState.Disconnected)
            delay(pollIntervalMs)
            continue
        }
        stateOf(instance)
            .takeWhile { current() === instance }
            .collect { emit(it) }
        // Экземпляр сменился: до первого состояния нового считаем, что подключения нет.
        emit(SnapbugConnectionState.Disconnected)
    }
}.distinctUntilChanged()

/** [connectionStateFlowOf], сжатый до «подключено ли». */
internal fun <T : Any> connectedFlowOf(
    current: () -> T?,
    stateOf: (T) -> Flow<SnapbugConnectionState>,
    pollIntervalMs: Long = 1_000,
): Flow<Boolean> = connectionStateFlowOf(current, stateOf, pollIntervalMs)
    .map { it is SnapbugConnectionState.Connected }
    .distinctUntilChanged()
