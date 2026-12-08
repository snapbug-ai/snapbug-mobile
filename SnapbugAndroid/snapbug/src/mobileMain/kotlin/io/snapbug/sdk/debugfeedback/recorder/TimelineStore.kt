package io.snapbug.sdk.debugfeedback.recorder

import io.snapbug.sdk.debugfeedback.internal.currentTimeMillis
import io.snapbug.sdk.debugfeedback.internal.isoTimestamp
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Единственное место, где живёт таймлайн.
 *
 * Буфер и поллер навигации раньше принадлежали android-only `TimelineRecorder`;
 * подняты сюда, потому что источников событий стало четыре — обёртка Compose,
 * `Window.Callback` на Android, UIKit-жест на iOS и жизненный цикл, — а снапшот
 * обязаны видеть оба платформенных отправителя отчёта.
 *
 * Все методы безопасны к вызову до [configure]: до него хранилище просто ничего
 * не пишет и отдаёт `null` вместо снапшота.
 *
 * **Локинг.** Все поля состояния (`buffer`, `windowMs`, `screenNameProvider`,
 * `lastScreen`, `seededNav`, `pollSeq`, `appliedSeq`, `navJob`) читаются и
 * пишутся ТОЛЬКО под `synchronized(this)`, и каждая публичная операция берёт
 * этот лок ровно один раз на весь свой read-modify-write, а не по отдельному
 * полю — иначе конкурентный `shutdown()`/`configure()` между двумя локами
 * может склеить несовместимые куски состояния (например, буфер одной сессии
 * с `windowMs` другой).
 *
 * **Провайдер (`screenNameProvider`) — код хоста, вызывается БЕЗ какого-либо
 * лока.** На Kotlin/Native `synchronized(this)` — это не переиспользуемый JVM
 * intrinsic-монитор, а обычный мьютекс без реентрантности: если бы провайдер
 * вызывался под локом и транзитивно дошёл до другого метода `TimelineStore`,
 * приложение бы наглухо остановилось на iOS (и только на iOS — на JVM тот же
 * код по-тихому прошёл бы за счёт реентрантности). Поэтому ни [record], ни
 * [snapshot], ни [pollNavigationOnce] не держат никакой лок во время вызова
 * `provider.invoke()`.
 *
 * Это создаёт классический TOCTOU: провайдер читается вне лока, а запись в
 * `lastScreen` — под локом отдельно, и без защиты два перекрывающихся вызова
 * [pollNavigationOnce] (фоновый поллер + прямой вызов, как делает тест) могли
 * бы применить свои записи в порядке, обратном тому, в котором они читали
 * экран, откатив `lastScreen` назад и породив несуществовавший навигационный
 * переход. Решение — не лок, а тикет: `pollSeq` выдаёт монотонно растущий
 * номер атомарно с получением ссылки на провайдер (до его вызова), и
 * compare-and-swap применяет запись, только если её тикет старше уже
 * применённого (`appliedSeq`). Более ранний тикет, дочитавший провайдер
 * позже, чем более поздний, просто проигрывает CAS и отбрасывается — сам
 * `lastScreen` при этом никогда не откатывается назад.
 */
internal object TimelineStore : SynchronizedObject() {

    private const val NAV_POLL_INTERVAL_MS = 300L

    private var buffer: EventBuffer? = null
    private var windowMs: Long = 0L
    private var screenNameProvider: (() -> String?)? = null
    private var lastScreen: String? = null
    private var seededNav = false

    /** Тикет, выданный на входе в [pollNavigationOnce], ДО вызова провайдера. */
    private var pollSeq: Long = 0L

    /** Тикет последней записи, реально применённой к `lastScreen`. */
    private var appliedSeq: Long = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var navJob: Job? = null

    /** Снимок полей, нужных [snapshot], сделанный одним locked-чтением. */
    private class Session(
        val buffer: EventBuffer,
        val windowMs: Long,
        val screenNameProvider: (() -> String?)?,
    )

    /** Тикет на чтение экрана: провайдер + его порядковый номер. Оба — с одного locked-чтения. */
    private class PollTicket(val provider: () -> String?, val seq: Long)

    /** Результат compare-and-swap внутри [pollNavigationOnce]; `null` — эмитить нечего. */
    private class NavigationChange(val from: String?, val to: String?)

    fun configure(maxEvents: Int, maxAgeSeconds: Int, screenNameProvider: (() -> String?)?) {
        val previousJob = synchronized(this) {
            val oldJob = navJob
            buffer = EventBuffer(
                maxEvents = maxEvents,
                maxAgeMs = maxAgeSeconds.toLong() * 1000L,
            )
            windowMs = maxAgeSeconds.toLong() * 1000L
            this.screenNameProvider = screenNameProvider
            lastScreen = null
            seededNav = false
            navJob = if (screenNameProvider == null) {
                null
            } else {
                scope.launch {
                    while (isActive) {
                        pollNavigationOnce()
                        delay(NAV_POLL_INTERVAL_MS)
                    }
                }
            }
            oldJob
        }
        previousJob?.cancel()
    }

    fun shutdown() {
        val previousJob = synchronized(this) {
            val oldJob = navJob
            navJob = null
            buffer = null
            windowMs = 0L
            screenNameProvider = null
            lastScreen = null
            seededNav = false
            oldJob
        }
        previousJob?.cancel()
    }

    fun isActive(): Boolean = synchronized(this) { buffer != null }

    /** Имя экрана; исключение из провайдера потребителя гасится в `null`. */
    fun currentScreen(): String? {
        val provider = synchronized(this) { screenNameProvider } ?: return null
        return try {
            provider.invoke()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Метка времени и имя экрана подставляются здесь, чтобы ни один из четырёх
     * источников событий не считал их сам и не разошёлся с остальными.
     */
    fun record(build: (tsMs: Long, screen: String?) -> TimelineEvent) {
        val target = synchronized(this) { buffer } ?: return
        val event = try {
            build(currentTimeMillis(), currentScreen())
        } catch (_: Throwable) {
            return
        }
        target.add(event)
    }

    /**
     * Один шаг поллера. Отдельным методом — чтобы его мог позвать тест.
     *
     * Первый вызов после [configure] только запоминает экран: переход
     * `null → "Home"` — это не навигация, а запуск приложения, и событие о нём
     * пишет жизненный цикл.
     *
     * Провайдер вызывается БЕЗ лока (см. class doc). Чтобы это не открыло
     * TOCTOU-гонку между перекрывающимися вызовами (фоновый поллер + прямой
     * вызов теста), тикет [PollTicket.seq] выдаётся атомарно со взятием ссылки
     * на провайдер, а сам compare-and-swap над `lastScreen` применяет запись,
     * только если её тикет свежее уже применённого — более ранний по времени
     * чтения тикет, досчитавшийся позже, проигрывает и отбрасывается, так что
     * `lastScreen` никогда не откатывается на более старое значение. Значение
     * экрана, полученное здесь, используется и как `screen`, и как `to`
     * события — без второго вызова провайдера через [record].
     */
    fun pollNavigationOnce() {
        val ticket = synchronized(this) {
            val provider = screenNameProvider
            if (provider == null) null else PollTicket(provider, ++pollSeq)
        } ?: return

        val now = try {
            ticket.provider.invoke()
        } catch (_: Throwable) {
            null
        }

        val change = synchronized(this) {
            if (buffer == null || ticket.seq <= appliedSeq) {
                null
            } else {
                val seenBefore = seededNav
                val previous = lastScreen
                lastScreen = now
                seededNav = true
                appliedSeq = ticket.seq
                if (seenBefore && now != previous) NavigationChange(from = previous, to = now) else null
            }
        } ?: return

        pushNavigationEvent(from = change.from, to = change.to)
    }

    private fun pushNavigationEvent(from: String?, to: String?) {
        val target = synchronized(this) { buffer } ?: return
        target.add(
            TimelineEvent.Navigation(
                tsMs = currentTimeMillis(),
                screen = to,
                from = from,
                to = to,
            ),
        )
    }

    fun snapshot(): TimelineSnapshot? {
        val session = synchronized(this) {
            buffer?.let { Session(buffer = it, windowMs = windowMs, screenNameProvider = screenNameProvider) }
        } ?: return null
        val screen = session.screenNameProvider?.let { provider ->
            try {
                provider.invoke()
            } catch (_: Throwable) {
                null
            }
        }
        return TimelineSnapshot(
            collectedAt = isoTimestamp(currentTimeMillis()),
            windowMs = session.windowMs,
            screenAtCapture = screen,
            events = session.buffer.snapshot(),
        )
    }
}
