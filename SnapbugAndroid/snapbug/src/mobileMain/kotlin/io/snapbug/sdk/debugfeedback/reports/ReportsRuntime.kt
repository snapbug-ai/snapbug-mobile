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
 * The process's package store, builder and queue wired together.
 *
 * Invariants:
 * - [ReportStore.open] runs exactly once ([start] is idempotent), and every other method awaits it
 *   first. Methods called before [start] wait for it.
 * - Only [ReportQueue] writes `sending`/`sent`; they aren't touched here.
 * - A report in `sending` isn't deleted ([delete] → `false`).
 * - "Send again" ([resend]) is only a queue pass, and only when connected; it returns reports the
 *   desktop rejected to the queue ([ReportStore.clearRejected]), which the automatic pass on
 *   connect doesn't pick up.
 *
 * [listing] is re-read after open, [submit], [delete] and every state change the queue makes
 * ([ReportQueue.stateChanges]).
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

    /** Result of [ReportStore.open]: an open failure is delivered to every waiter instead of crashing the scope. */
    private val opened = CompletableDeferred<Result<Unit>>()

    /**
     * The latest connection value. Our own copy rather than the queue's flag: the queue collector
     * is busy during a pass and would only see a mid-pass disconnect after it.
     */
    private val connectedNow = MutableStateFlow(false)

    /** Re-reads under a mutex so a later store read is always written last. */
    private val refreshMutex = Mutex()

    private val _listing = MutableStateFlow<ReportListing?>(null)

    /** The latest listing; `null` means the store isn't open yet (or failed to open). */
    val listing: StateFlow<ReportListing?> = _listing.asStateFlow()

    /** Opens the store (once) and runs the queue on [connected]. Idempotent. */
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
            // Queue only after open; otherwise it would read an unopened store.
            queue.launchIn(scope, connectedNow)
            // StateFlow emits the current value at once: that's the first read after open.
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
     * Only when connected; otherwise a no-op returning `false`. Reports are already `pending`, no
     * rebuild. Clears [ReportState.rejected] on desktop-rejected reports (under the store mutex) and
     * starts a pass; if one is running, it repeats and sees them. With [reportId] only that report is
     * cleared: a button on one row must not push every rejected package through the relay at once.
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

    /** `false` if the report is `sending` now (or the store is unavailable). An unknown id gives `true`. */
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
     * Bytes of a package entry (e.g. `screenshots/0.jpg`) or `null`: no such report or entry, or the
     * package is unreadable. The package reader can't read a single entry, so the package is verified
     * and unpacked into a temp directory that's deleted in any case.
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
     * Copies `<reportId>.snapbug` to [shareDir]/[fileName] for the system "Share" ([copyForShare]:
     * streamed, previous copies deleted), or `null`: no such report, it's marked damaged, or the copy
     * failed (no space). A copy is handed out, not the package: the queue may delete it after
     * delivery while the recipient is still reading. A `sending` report can be copied — the package
     * is immutable, and a file open for reading survives deletion.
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

    /** Re-reads the listing. Store errors are logged; [listing] stays as it was. */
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
        // The entry isn't in the manifest: no point unpacking the whole package (with video) to refuse.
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
 * Process singleton over [ReportsEngine] with real dependencies: the store in [reportStoreDir],
 * delivery via the package protocol through the debug-feedback plugin of the current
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
     * The running engine or `null`, for screens: the SDK may start after a screen opened, and the
     * screen must see that rather than remember "not started" forever.
     */
    val engineState: StateFlow<ReportsEngine?> = _engineState.asStateFlow()

    private val storeRef = AtomicReference<ReportStore?>(null)

    /**
     * The plugin is looked up on every delivery: `Snapbug.instance` appears later and may change.
     * A package whose project was picked for another desktop goes without it ([deliverForPairing]).
     */
    private val transport = PackageTransport { reportId, pkg, size, sha256 ->
        val sdk = Snapbug.instance
        val plugin = sdk?.getPlugin(SnapbugDebugFeedbackPlugin::class)
            ?: return@PackageTransport DeliveryOutcome.Failed("not connected")
        val projectRoom = storeRef.load()?.state(reportId)?.projectRoom
        deliverForPairing(pkg, size, sha256, projectRoom, sdk.pairingRoom, SystemFileSystem, SystemTemporaryDirectory) { p, s, h ->
            ProtocolPackageTransport(plugin.asPackageChannel()).deliver(reportId, p, s, h)
        }
    }

    /**
     * Creates the store, builder and queue and starts them. A repeated call does nothing, even with
     * a different config: [DebugFeedbackConfig.maxReportStorageBytes] is taken from the first call
     * for the rest of the process. If the store directory is unavailable (Android: `initFileSystem`
     * not called), the error is logged, the runtime stays unstarted ([isStarted] is `false`) and the
     * host app doesn't crash.
     */
    fun start(config: DebugFeedbackConfig) {
        if (engineRef.load() != null) return
        // Old-path reports directory: once per process, in the background; independent of whether
        // the store below comes up.
        LegacyReportsCleanup.runOnce(scope)
        val store = try {
            ReportStore(reportStoreDir(), maxBytes = config.maxReportStorageBytes)
        } catch (e: Exception) {
            SnapbugLogger.logError("$TAG: report store directory is not available", e)
            return
        }
        val queue = ReportQueue(store, transport, log = { message, throwable -> SnapbugLogger.logError(message, throwable) })
        val engine = ReportsEngine(store, ReportBuilder(store, pairingRoom = { Snapbug.instance?.pairingRoom }), queue, scope)
        // Two concurrent start() calls: one wins, the other engine is never started and is dropped
        // (its constructors open and write nothing).
        if (engineRef.compareAndSet(null, engine)) {
            storeRef.store(store)
            engine.start(connected)
            _engineState.value = engine
        }
    }

    /** Throws [IllegalStateException] before [start]. */
    val engine: ReportsEngine
        get() = engineRef.load() ?: throw IllegalStateException("ReportsRuntime.start() was not called")

    val isStarted: Boolean get() = engineRef.load() != null

    /** Tests only: install an engine (or `null` to go back to "not started"). */
    internal fun installForTest(engine: ReportsEngine?) {
        engineRef.store(engine)
        _engineState.value = engine
    }

    /**
     * Connection state of the current `Snapbug.instance`, for screens (the header dot). Follows SDK
     * instance changes like the queue's flow does, instead of remembering the instance from when the
     * screen opened. Cold: each subscriber polls on its own; one object per process, so
     * `collectAsState` in Compose doesn't resubscribe on every recomposition.
     */
    val connectionState: Flow<SnapbugConnectionState> =
        connectionStateFlowOf(current = { Snapbug.instance }, stateOf = { it.connectionState })

    /** "Connected?" — the same flow the queue uses to decide when to send. */
    val connected: Flow<Boolean> =
        connectedFlowOf(current = { Snapbug.instance }, stateOf = { it.connectionState })
}

/**
 * Connection state of the current SDK instance. While there's no instance: [SnapbugConnectionState.Disconnected]
 * and a check every [pollIntervalMs]; once it appears, no polling — the flow follows its
 * `connectionState`. `snapbug` has no "instance appeared" flow, hence the polling until then. An
 * instance change (a repeated `startSnapbug`) is noticed on the next state change of the old one,
 * without constant polling.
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
        // The instance changed: until the new one's first state, assume disconnected.
        emit(SnapbugConnectionState.Disconnected)
    }
}.distinctUntilChanged()

/** [connectionStateFlowOf] reduced to "connected?". */
internal fun <T : Any> connectedFlowOf(
    current: () -> T?,
    stateOf: (T) -> Flow<SnapbugConnectionState>,
    pollIntervalMs: Long = 1_000,
): Flow<Boolean> = connectionStateFlowOf(current, stateOf, pollIntervalMs)
    .map { it is SnapbugConnectionState.Connected }
    .distinctUntilChanged()
