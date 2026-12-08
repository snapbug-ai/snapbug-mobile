package io.snapbug.reportcore

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@InternalSnapbugApi
sealed interface DeliveryOutcome {
    /** Десктоп подтвердил приём (`packageAck`). */
    class Delivered(val taskId: String) : DeliveryOutcome
    /** Временная неудача (канал, таймаут): проход очереди останавливается. */
    class Failed(val error: String) : DeliveryOutcome
    /** Десктоп отказал окончательно (`packageReject{restart=false}`): отчёт остаётся pending
     *  с lastError и признаком `rejected` (автоматически больше не отправляется, только по
     *  кнопке), проход идёт к следующему отчёту. */
    class Rejected(val reason: String) : DeliveryOutcome
}

/** Доставка одного пакета к десктопу. Настоящая реализация — протокол `packageOffer`…`packageAck` (план 3). */
@InternalSnapbugApi
fun interface PackageTransport {
    suspend fun deliver(reportId: String, pkg: Path, size: Long, sha256: String): DeliveryOutcome
}

/**
 * Отправляет `pending` по одному, старые первыми; список запрашивается заново после каждой
 * отправки, поэтому отчёт, добавленный во время прохода, всё равно уходит в этом подключении.
 * Первая неудача ([DeliveryOutcome.Failed]) останавливает весь проход: канал, скорее всего,
 * потерян, а повтор — на следующем подключении или по кнопке, без цикла повторов внутри одного
 * подключения. Окончательный отказ десктопа ([DeliveryOutcome.Rejected]) касается только этого
 * отчёта: он остаётся `pending` с `lastError` и признаком [ReportState.rejected], а проход идёт
 * дальше. Отвергнутый [ReportStore.pendingOldestFirst] не отдаёт — ни в этом проходе, ни на
 * следующих подключениях; вернуть его в очередь может только «Отправить снова»
 * ([ReportStore.clearRejected] перед [flush]).
 *
 * Бесконечного цикла внутри прохода нет: каждый выбранный отчёт выходит из числа кандидатов —
 * `sent`, `rejected`, удалён между выбором и захватом, или временная неудача, которая
 * останавливает проход. Вернуть его в кандидаты может только [ReportStore.clearRejected] по
 * кнопке — это конечное число повторов.
 *
 * Проход держится не мьютексом, а атомарным состоянием [STATE_IDLE]/[STATE_RUNNING]/[STATE_RERUN]:
 * параллельный вызов [flush] во время уже идущего прохода не блокируется и не пропадает молча —
 * он поднимает состояние до [STATE_RERUN]. Текущий проход перед остановкой (когда `pending` пуст)
 * пытается перейти RUNNING → IDLE через `compareAndSet`; если переход не удался, значит кто-то
 * успел попросить повтор — проход возвращается в RUNNING и проверяет список снова. Сам
 * `compareAndSet` атомарен, поэтому гонка «проверили пусто — тут же попросили ещё раз» не
 * теряет запрос ни при каком порядке потоков.
 */
@OptIn(ExperimentalAtomicApi::class)
@InternalSnapbugApi
class ReportQueue(
    private val store: ReportStore,
    private val transport: PackageTransport,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
) {
    /** Только для тестов: вызывается после выбора отчёта и до его захвата в отправку. */
    internal var onPicked: suspend (reportId: String) -> Unit = {}

    private val state = AtomicInt(STATE_IDLE)

    /** 0/1 вместо Boolean: тот же атомарный тип, что и [state], без отдельной зависимости на AtomicBoolean. */
    private val connectedFlag = AtomicInt(0)

    private val _stateChanges = MutableStateFlow(0L)

    /**
     * Счётчик изменений состояния отчётов, которые сделала сама очередь (`sending`, `sent`,
     * неудача). Растёт после каждой записи в хранилище; значение ничего не значит, важен сам
     * факт смены. Подписчик (список отчётов) перечитывает хранилище: проход очереди идёт мимо
     * него, и без этого сигнала «отправляется»/«отправлен» не дошли бы до экрана.
     */
    val stateChanges: StateFlow<Long> = _stateChanges.asStateFlow()

    private fun changed() {
        _stateChanges.update { it + 1 }
    }

    /** Один проход, старые первыми; после каждой отправки список запрашивается заново. */
    suspend fun flush() {
        while (true) {
            if (state.compareAndSet(STATE_IDLE, STATE_RUNNING)) break
            // Проход уже идёт: не ждём и не запускаем второй — поднимаем флаг повтора (если он
            // уже поднят, ничего не меняем: одного лишнего прохода достаточно для любого числа
            // одновременных запросов). Если между двумя CAS проход успел закончиться (RUNNING →
            // IDLE), просьба иначе потерялась бы — поэтому круг заново: займём IDLE сами.
            if (state.compareAndSet(STATE_RUNNING, STATE_RERUN) || state.load() == STATE_RERUN) return
        }
        // true, если из цикла вышли через собственный успешный переход RUNNING → IDLE: тогда
        // владение уже могло перейти следующему flush(), и finally не должен его перезатирать.
        var settled = false
        try {
            while (true) {
                val id = store.pendingOldestFirst().firstOrNull()
                if (id == null) {
                    if (state.compareAndSet(STATE_RUNNING, STATE_IDLE)) {
                        settled = true
                        return
                    }
                    state.store(STATE_RUNNING)
                    continue
                }
                onPicked(id)
                // Захват атомарен: удалённый или уже не pending отчёт между выбором и захватом
                // просто пропускается, транспорт его не видит.
                val current = store.claimForSending(id) ?: continue
                changed()
                val outcome = try {
                    transport.deliver(id, store.packagePath(id), current.size, current.sha256)
                } catch (e: CancellationException) {
                    // Отмена — не «неудача»: пакет не должен застыть в sending до перезапуска.
                    // NonCancellable — иначе запись отменённого состояния сама бросит CancellationException.
                    // runCatching — иначе провал самого markFailed (диск, битое состояние) подменил бы
                    // исходную отмену собственным исключением: наружу должна уйти именно она.
                    withContext(NonCancellable) { runCatching { store.markFailed(id, "cancelled") } }
                    changed()
                    throw e
                } catch (e: Exception) {
                    DeliveryOutcome.Failed(e.message ?: e::class.simpleName ?: "error")
                }
                when (outcome) {
                    is DeliveryOutcome.Delivered -> {
                        store.markSent(id)
                        changed()
                    }
                    // Окончательный отказ касается только этого пакета: канал жив, идём дальше.
                    // markRejected убирает отчёт из кандидатов — до кнопки «Отправить снова».
                    is DeliveryOutcome.Rejected -> {
                        store.markRejected(id, outcome.reason)
                        changed()
                    }
                    is DeliveryOutcome.Failed -> {
                        store.markFailed(id, outcome.error)
                        changed()
                        // Неудача останавливает весь проход: любой отложенный повтор для этого
                        // подключения не имеет смысла — следующий return ниже его отбрасывает.
                        return
                    }
                }
            }
        } finally {
            // Нормальный выход уже сам перевёл состояние (settled == true). Сюда попадаем при
            // исключении (в т.ч. отмене) или при остановке по неудаче — без этого очередь
            // застыла бы в RUNNING/RERUN навсегда, и следующий flush() решил бы, что она занята.
            if (!settled) state.store(STATE_IDLE)
        }
    }

    /** Проход на каждом переходе в «подключено»; при завершении сбора — снова «не подключено». */
    fun launchIn(scope: CoroutineScope, connected: Flow<Boolean>): Job = scope.launch {
        try {
            connected.distinctUntilChanged().collect { isConnected ->
                connectedFlag.store(if (isConnected) 1 else 0)
                if (isConnected) runFlushCatching()
            }
        } finally {
            connectedFlag.store(0)
        }
    }

    /** Новый отчёт уходит сразу, если канал уже открыт. */
    fun onReportAdded(scope: CoroutineScope) {
        if (connectedFlag.load() == 1) scope.launch { runFlushCatching() }
    }

    /** `ReportStore` может бросить (диск, повреждённое состояние) — это не должно уронить
     *  ни коллектор потока подключения, ни вызывающего [onReportAdded]. */
    private suspend fun runFlushCatching() {
        try {
            flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("ReportQueue.flush failed: ${e.message ?: e::class.simpleName ?: "error"}", e)
        }
    }

    private companion object {
        const val STATE_IDLE = 0
        const val STATE_RUNNING = 1
        const val STATE_RERUN = 2
    }
}
