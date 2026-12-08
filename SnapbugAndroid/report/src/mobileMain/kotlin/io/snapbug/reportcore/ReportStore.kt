package io.snapbug.reportcore

import io.snapbug.reportpackage.InvalidPackageException
import io.snapbug.reportpackage.PackageDigest
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.reportpackage.ReportManifest
import io.snapbug.reportpackage.ReportPackageReader
import io.snapbug.reportpackage.WrittenPackage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Clock

@InternalSnapbugApi
class StoredReport(
    val reportId: String,
    val state: ReportState,
    /** `null` — пакет не читается: показать «повреждён», дать удалить. */
    val manifest: ReportManifest?,
    val thumbnail: ByteArray?,
) {
    val isCorrupt: Boolean get() = manifest == null
}

@InternalSnapbugApi
class ReportListing(
    val reports: List<StoredReport>,
    /** Неотправленные одни занимают больше лимита: «мало места, есть неотправленные». */
    val lowSpaceWithPending: Boolean,
)

/**
 * Готовые пакеты `<reportId>.snapbug` и их состояние отправки (`state.json`). Отдельного
 * индекса с копией данных нет: список строится из голов пакетов. Все операции
 * сериализованы мьютексом и идут на IO-диспетчере.
 */
@InternalSnapbugApi
class ReportStore(
    val dir: Path,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val fs: FileSystem = SystemFileSystem,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val reader = ReportPackageReader(fs)
    private val stateFile = ReportStateFile(fs, Path(dir, STATE_FILE))
    private var states: MutableMap<String, ReportState> = mutableMapOf()
    /** Пока `false`, прочие публичные методы отказывают: состояние ещё не считано с диска. */
    private var opened = false

    fun packagePath(reportId: String): Path {
        require(PackagePaths.isValidReportId(reportId)) { "unsafe reportId $reportId" }
        return Path(dir, reportId + EXTENSION)
    }

    /** Сверка с диском: `.tmp` удаляются, `sending` → `pending`, пакеты без состояния подхватываются, состояние без пакета выбрасывается. */
    suspend fun open() = locked {
        fs.createDirectories(dir)
        val onDisk = HashSet<String>()
        for (file in fs.list(dir)) {
            val name = file.name
            when {
                name.endsWith(".tmp") -> runCatching { fs.delete(file, mustExist = false) }
                name.endsWith(EXTENSION) -> {
                    val id = name.removeSuffix(EXTENSION)
                    if (PackagePaths.isValidReportId(id)) onDisk += id
                }
            }
        }
        val loaded = stateFile.load()
        val merged = mutableMapOf<String, ReportState>()
        for (id in onDisk) {
            val known = loaded[id]
            merged[id] = when {
                known == null -> adopt(id)
                known.status == ReportStatus.SENDING -> known.copy(status = ReportStatus.PENDING)
                else -> known
            }
        }
        states = merged
        enforceLimit()
        stateFile.save(states)
        opened = true
    }

    suspend fun add(written: WrittenPackage) = locked {
        checkOpened()
        val id = written.manifest.reportId
        require(written.path == packagePath(id)) { "package ${written.path} is not at ${packagePath(id)}" }
        // Save-before-mutate: `states` меняется только после успешного save, иначе провал
        // записи на диск оставил бы память с записью, которой на диске ещё нет.
        val updated = states.toMutableMap()
        updated[id] = ReportState(ReportStatus.PENDING, written.digest.size, written.digest.sha256, written.manifest.createdAtMs)
        stateFile.save(updated)
        states = updated
    }

    suspend fun list(): ReportListing = locked {
        checkOpened()
        val reports = states.entries
            .map { (id, state) -> read(id, state) }
            .sortedByDescending { it.state.createdAtMs }
        ReportListing(reports, lowSpaceWithPending = pendingBytes() > maxBytes)
    }

    /**
     * Кандидаты на отправку, старые первыми. Исключены повреждённые ([ReportState.corrupt]) —
     * битый файл не должен стопорить очередь остальным — и отвергнутые десктопом
     * ([ReportState.rejected]) — их повтор только по кнопке, через [clearRejected].
     */
    suspend fun pendingOldestFirst(): List<String> = locked {
        checkOpened()
        states.entries.filter { it.value.isSendable() }
            .sortedBy { it.value.createdAtMs }
            .map { it.key }
    }

    suspend fun state(reportId: String): ReportState? = locked {
        checkOpened()
        states[reportId]
    }

    /** Безусловный перевод в `sending` (для тестов состояния); очередь берёт отчёт через [claimForSending]. */
    suspend fun markSending(reportId: String) = update(reportId) { it.copy(status = ReportStatus.SENDING) }

    /**
     * Берёт отчёт в отправку: `pending` (не `corrupt` и не `rejected`) → `sending` одним захватом
     * мьютекса и возвращает новое состояние; иначе (удалён, уже `sending`/`sent`, повреждён,
     * отвергнут десктопом) — `null`.
     * Отдельные `state()` и [markSending] оставляли окно: [deleteUnlessSending] между ними
     * удалял ещё `pending` отчёт, а транспорт получал size/sha256 уже удалённого пакета.
     * Вызывает только очередь.
     */
    suspend fun claimForSending(reportId: String): ReportState? = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked null
        if (!current.isSendable()) return@locked null
        val claimed = current.copy(status = ReportStatus.SENDING)
        // Save-before-mutate, как в update().
        val updated = states.toMutableMap()
        updated[reportId] = claimed
        stateFile.save(updated)
        states = updated
        claimed
    }

    /** Ставит `sent` и сразу применяет лимит объёма: старейшие уже отправленные могут быть удалены. */
    suspend fun markSent(reportId: String) = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked
        states[reportId] = current.copy(status = ReportStatus.SENT, sentAtMs = clock(), lastError = null, rejected = false)
        enforceLimit()
        stateFile.save(states)
    }

    /** Временная неудача: `pending` с причиной, автоматический проход повторит отчёт на следующем подключении. */
    suspend fun markFailed(reportId: String, error: String) = update(reportId) {
        it.copy(status = ReportStatus.PENDING, attempts = it.attempts + 1, lastError = error, rejected = false)
    }

    /**
     * Окончательный отказ десктопа: `pending` с причиной и признаком [ReportState.rejected] —
     * одной записью, чтобы между «pending» и «rejected» не было окна, в котором проход очереди
     * успел бы взять отчёт снова.
     */
    suspend fun markRejected(reportId: String, reason: String) = update(reportId) {
        it.copy(status = ReportStatus.PENDING, attempts = it.attempts + 1, lastError = reason, rejected = true)
    }

    /**
     * «Отправить снова»: снимает [ReportState.rejected] со всех отвергнутых, и следующий проход
     * очереди берёт их наравне с остальными `pending`. [ReportState.lastError] остаётся — бейдж
     * «не отправлено» с причиной держится до новой попытки. Ничего не поменялось — диск не трогается.
     */
    suspend fun clearRejected(reportId: String? = null) = locked {
        checkOpened()
        fun targets(id: String, state: ReportState) = state.rejected && (reportId == null || id == reportId)
        if (states.none { (id, state) -> targets(id, state) }) return@locked
        // Save-before-mutate, как в update().
        val updated = states.mapValues { (id, state) -> if (targets(id, state)) state.copy(rejected = false) else state }
            .toMutableMap()
        stateFile.save(updated)
        states = updated
    }

    suspend fun delete(reportId: String) = locked {
        checkOpened()
        fs.delete(packagePath(reportId), mustExist = false)
        if (states.remove(reportId) != null) stateFile.save(states)
    }

    /**
     * Как [delete], но отказывает (`false`), если отчёт сейчас `sending`. Проверка и удаление —
     * под одним мьютексом: между ними очередь не успеет взять отчёт в отправку
     * ([claimForSending] ждёт того же мьютекса), и транспорт не останется без файла посреди передачи.
     */
    suspend fun deleteUnlessSending(reportId: String): Boolean = locked {
        checkOpened()
        if (states[reportId]?.status == ReportStatus.SENDING) return@locked false
        fs.delete(packagePath(reportId), mustExist = false)
        if (states.remove(reportId) != null) stateFile.save(states)
        true
    }

    private suspend fun update(reportId: String, change: (ReportState) -> ReportState) = locked {
        checkOpened()
        val current = states[reportId] ?: return@locked
        // Save-before-mutate, как в add(): провал stateFile.save() не должен оставить states
        // с записью, которой на диске ещё нет.
        val updated = states.toMutableMap()
        updated[reportId] = change(current)
        stateFile.save(updated)
        states = updated
    }

    private fun checkOpened() = check(opened) { "ReportStore.open() was not called" }

    private fun ReportState.isSendable(): Boolean = status == ReportStatus.PENDING && !corrupt && !rejected

    /** Удаляет старейшие `sent`, пока общий объём больше лимита. `pending`/`sending` не трогает никогда. */
    private fun enforceLimit() {
        var total = states.values.sumOf { it.size }
        if (total <= maxBytes) return
        // Пары, а не Map.Entry: запись в Kotlin/Native HashMap становится недействительной после
        // states.remove, и чтение её ключа в цикле бросает ConcurrentModificationException.
        val victims = states.filter { it.value.status == ReportStatus.SENT }
            .map { it.key to it.value }
            .sortedBy { it.second.sentAtMs ?: 0L }
        for ((id, state) in victims) {
            if (total <= maxBytes) break
            fs.delete(packagePath(id), mustExist = false)
            states.remove(id)
            total -= state.size
        }
    }

    private fun adopt(id: String): ReportState {
        val path = packagePath(id)
        // Повреждённый или недоступный файл не должен ронять open(): подхватываем как pending
        // с нулевым отпечатком, помечаем corrupt (очередь его не отправляет), list() покажет
        // его повреждённым через read().
        val digest = try {
            PackageDigest.of(path, fs)
        } catch (e: IOException) {
            null
        }
        if (digest == null) {
            return ReportState(ReportStatus.PENDING, size = 0L, sha256 = "", createdAtMs = 0L, corrupt = true)
        }
        val createdAt = try {
            reader.readManifest(path).createdAtMs
        } catch (e: InvalidPackageException) {
            null
        } catch (e: IOException) {
            null
        }
        return ReportState(
            ReportStatus.PENDING, digest.size, digest.sha256,
            createdAtMs = createdAt ?: 0L, corrupt = createdAt == null,
        )
    }

    private fun read(id: String, state: ReportState): StoredReport = try {
        val head = reader.readHead(packagePath(id))
        StoredReport(id, state, head.manifest, head.thumbnail)
    } catch (e: InvalidPackageException) {
        StoredReport(id, state, null, null)
    } catch (e: IOException) {
        StoredReport(id, state, null, null)
    }

    private fun pendingBytes(): Long = states.values.filter { it.status != ReportStatus.SENT }.sumOf { it.size }

    private suspend fun <T> locked(block: () -> T): T = withContext(io) { mutex.withLock { block() } }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 500L * 1024 * 1024
        private const val STATE_FILE = "state.json"
        private const val EXTENSION = ".snapbug"
    }
}
