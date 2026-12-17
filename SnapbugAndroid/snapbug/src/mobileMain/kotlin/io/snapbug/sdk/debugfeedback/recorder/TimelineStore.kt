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
 * The single home of the timeline. Event sources are the Compose wrapper, `Window.Callback` on
 * Android, the UIKit gesture on iOS and the lifecycle; both platform report senders read the snapshot.
 *
 * All methods are safe before [configure]: until then the store writes nothing and returns `null`
 * instead of a snapshot.
 *
 * **Locking.** All state fields (`buffer`, `windowMs`, `screenNameProvider`, `lastScreen`,
 * `seededNav`, `pollSeq`, `appliedSeq`, `navJob`) are read and written ONLY under
 * `synchronized(this)`, and each public operation takes the lock exactly once for its whole
 * read-modify-write, not per field — otherwise a concurrent `shutdown()`/`configure()` between two
 * locks could mix incompatible state (e.g. one session's buffer with another's `windowMs`).
 *
 * **The provider (`screenNameProvider`) is host code and is called WITHOUT any lock.** On
 * Kotlin/Native `synchronized(this)` is a plain non-reentrant mutex, not a JVM monitor: if the
 * provider ran under the lock and transitively reached another `TimelineStore` method, the app
 * would deadlock on iOS (only on iOS — the JVM would get away with it thanks to reentrancy). So
 * neither [record], [snapshot] nor [pollNavigationOnce] holds a lock during `provider.invoke()`.
 *
 * That opens a TOCTOU race: the provider is read outside the lock and `lastScreen` is written
 * under it separately, so two overlapping [pollNavigationOnce] calls (background poller + a direct
 * call, as in tests) could apply their writes in reverse order, rolling `lastScreen` back and
 * emitting a navigation that never happened. The fix is a ticket, not a lock: `pollSeq` hands out
 * a monotonic number atomically with taking the provider reference (before calling it), and a
 * compare-and-swap applies the write only if its ticket is newer than `appliedSeq`. An earlier
 * ticket that finishes later loses the CAS and is dropped; `lastScreen` never goes backwards.
 */
internal object TimelineStore : SynchronizedObject() {

    private const val NAV_POLL_INTERVAL_MS = 300L

    private var buffer: EventBuffer? = null
    private var windowMs: Long = 0L
    private var screenNameProvider: (() -> String?)? = null
    private var lastScreen: String? = null
    private var seededNav = false

    /** Ticket issued on entry to [pollNavigationOnce], BEFORE the provider is called. */
    private var pollSeq: Long = 0L

    /** Ticket of the last write actually applied to `lastScreen`. */
    private var appliedSeq: Long = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var navJob: Job? = null

    /** Fields needed by [snapshot], taken in one locked read. */
    private class Session(
        val buffer: EventBuffer,
        val windowMs: Long,
        val screenNameProvider: (() -> String?)?,
    )

    /** Screen read ticket: the provider plus its sequence number, both from one locked read. */
    private class PollTicket(val provider: () -> String?, val seq: Long)

    /** Result of the compare-and-swap in [pollNavigationOnce]; `null` means nothing to emit. */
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

    /** Screen name; an exception from the consumer's provider becomes `null`. */
    fun currentScreen(): String? {
        val provider = synchronized(this) { screenNameProvider } ?: return null
        return try {
            provider.invoke()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Timestamp and screen name are filled in here so none of the event sources computes them on
     * its own and drifts from the others.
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
     * One poller step; a separate method so tests can call it.
     *
     * The first call after [configure] only remembers the screen: `null → "Home"` isn't navigation
     * but app start, and the lifecycle records that event.
     *
     * The provider is called WITHOUT the lock (see class doc); the [PollTicket.seq] ticket and the
     * compare-and-swap on `lastScreen` keep overlapping calls from rolling it back. The screen
     * value read here is used both as the event's `screen` and `to`, without a second provider
     * call via [record].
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
