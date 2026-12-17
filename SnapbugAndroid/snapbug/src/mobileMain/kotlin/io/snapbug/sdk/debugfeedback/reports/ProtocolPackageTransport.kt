// The plugin's package transfer methods are gated by `SnapbugMarker`: it's an internal SDK protocol,
// and this file is its only consumer in the module.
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

/** Channel to the desktop for one package transfer protocol. */
internal interface PackageChannel {
    val responses: Flow<PackageResponse>
    suspend fun offer(reportId: String, transferId: String, size: Long, sha256: String)
    /** [frame] already carries the `SBP1` tag. false means the channel didn't accept the frame. */
    suspend fun sendFrame(frame: ByteArray): Boolean
    suspend fun end(reportId: String, transferId: String)
    /** Transport generation: when it changes, frames go over a different connection. */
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
 * `packageOffer` → `packageAccept{offset}` → 64 KB `SBP1` chunks → `packageEnd` → `packageAck`.
 * `packageReject{restart=true}` (overflow, checksum_mismatch, no_transfer) gets one retry from
 * scratch; exhausted retries are [DeliveryOutcome.Failed]. `packageReject{restart=false}` is a final
 * desktop refusal, [DeliveryOutcome.Rejected]: retrying the package in the same pass is pointless.
 *
 * Each attempt gets its own `transferId`, and replies are accepted only for the attempt's
 * (`reportId`, `transferId`) pair, so a late reply to a previous attempt (e.g. `Reject(no_transfer)`
 * to its `packageEnd`) can't derail a new one. The desktop sends at most one terminal reply (`Ack`
 * or `Reject`) per attempt, so a terminal reply mid-stream (the desktop aborted: overflow, write
 * error) ends the attempt at once, without sending the remaining frames or `packageEnd`.
 *
 * The offer reply is awaited for [replyTimeoutMs] plus the time the desktop needs to hash the
 * already received `.part` prefix (up to `size` bytes) at [offerBytesPerSecond]; the end reply for
 * [replyTimeoutMs] plus the time to verify and unpack a `size` package at [endBytesPerSecond]. A
 * channel that doesn't accept a frame for longer than [stallTimeoutMs] (including a hung
 * [PackageChannel.sendFrame] call, which the Ktor iOS transport doesn't reliably reflect in its send
 * queue) is a failure. A transport change ([PackageChannel.epoch]) mid-attempt is also a failure
 * without retry: the next queue pass resumes from the offset the desktop names. On any failure the
 * report stays `pending`.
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
        // UNDISPATCHED: subscribed before the offer is sent, so the reply can't slip by.
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            channel.responses
                .filter { it.reportId == reportId && it.transferId == transferId }
                .collect { replies.send(it) }
        }
        try {
            // Transport generation before the offer: the offer and all frames of this attempt must
            // go over one connection, or the desktop sees chunks from another source and drops them.
            val epoch = channel.epoch()
            // channel.offer/end may throw (no connection); the exception propagates
            // (ReportQueue.flush turns it into DeliveryOutcome.Failed), but the listener must still
            // be cancelled — it's in this block's finally.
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
                    // Last check before end: a reply that came after the last frame, and a transport
                    // change that happened during it.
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
     * The `packageEnd` reply comes after the desktop verifies and unpacks the package, which grows
     * with size: `size / endBytesPerSecond` seconds are added to the base [replyTimeoutMs].
     */
    private fun endReplyTimeoutMs(size: Long): Long = replyTimeoutMs + size * 1000 / endBytesPerSecond

    /**
     * Before `packageAccept` the desktop hashes the already received `.part` prefix to name the
     * resume offset; the prefix can be almost the whole package, so `size / offerBytesPerSecond`
     * seconds are added to [replyTimeoutMs].
     */
    private fun offerReplyTimeoutMs(size: Long): Long = replyTimeoutMs + size * 1000 / offerBytesPerSecond

    /** restart=true: retry from scratch; restart=false: final refusal, [DeliveryOutcome.Rejected]. */
    private fun reject(response: PackageResponse.Reject): Attempt =
        if (response.restart) Attempt.Restart(response.reason) else Attempt.Done(DeliveryOutcome.Rejected(response.reason))

    /** A reply before `packageEnd`: the desktop aborted, or replied out of protocol. */
    private fun midStream(response: PackageResponse): Attempt = when (response) {
        is PackageResponse.Reject -> reject(response)
        is PackageResponse.Ack -> Attempt.Done(DeliveryOutcome.Delivered(response.taskId))
        is PackageResponse.Accept -> Attempt.Done(DeliveryOutcome.Failed("unexpected packageAccept"))
    }

    private fun transportChanged(): Attempt = Attempt.Done(DeliveryOutcome.Failed(TRANSPORT_CHANGED))

    /**
     * Sends the package from [offset]. null means the channel accepted all frames; otherwise the
     * outcome that cut the stream: a terminal desktop reply, a transport change or a stalled channel.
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
                // Let the reply listener deliver what has already arrived: without this suspension
                // point a channel that accepts frames without waiting would starve it until the end
                // of the stream, and a desktop refusal would only be noticed after packageEnd.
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
     * A refusal (`sendFrame` returned false) is retried after [RETRY_DELAY_MS] while the transport
     * is the same (after a generation change retrying is pointless: the frame would go over another
     * connection). A hung call (on iOS the Ktor send queue isn't measured; the frame may never
     * return) is covered by bounding the whole retry loop with one [withTimeoutOrNull] of
     * [stallTimeoutMs]; `null` (timed out) counts as the same "channel stalled" refusal.
     *
     * One timeout for the whole loop rather than a wall-clock check around it: `TimeSource.Monotonic`
     * measures real time, while `delay` in `runTest` uses virtual time, so such a check would never
     * fire and the test would hang. `withTimeoutOrNull` schedules cancellation on the same
     * dispatcher/virtual clock as `delay`, so repeated refusals and a hung call share one budget per
     * frame: at most [stallTimeoutMs] in total.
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
        /** Rate at which the desktop verifies and unpacks a package, for the end reply timeout: 20 MiB/s. */
        const val END_BYTES_PER_SECOND: Long = 20L * 1024 * 1024
        /** Rate at which the desktop hashes the `.part` prefix before `packageAccept`, for the offer reply timeout: 100 MiB/s. */
        const val OFFER_BYTES_PER_SECOND: Long = 100L * 1024 * 1024
        const val TRANSPORT_CHANGED = "transport changed"
        val MAGIC = "SBP1".encodeToByteArray()
        private val TRANSFER_ID_ALPHABET = "0123456789abcdef".toCharArray()

        /**
         * Transfer attempt id: 16 random bytes in hex (32 chars, fits `[A-Za-z0-9_-]{8,64}`). Only
         * uniqueness across attempts matters, not secrecy.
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
