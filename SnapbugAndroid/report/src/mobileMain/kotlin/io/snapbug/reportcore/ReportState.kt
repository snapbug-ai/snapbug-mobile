package io.snapbug.reportcore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@InternalSnapbugApi
enum class ReportStatus {
    @SerialName("pending") PENDING,
    @SerialName("sending") SENDING,
    @SerialName("sent") SENT,
}

/**
 * Delivery state of one package. Kept outside the package: the package is immutable, the status
 * changes. `size`/`sha256` are computed once on add and not recomputed on send. `createdAtMs`
 * duplicates the manifest so the queue can be ordered without reading packages.
 */
@Serializable
@InternalSnapbugApi
data class ReportState(
    val status: ReportStatus,
    val size: Long,
    val sha256: String,
    val createdAtMs: Long,
    val sentAtMs: Long? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    /**
     * The package was picked up by [ReportStore.open] but its digest or manifest can't be read.
     * It stays in the list (`isCorrupt` in `StoredReport`, for the UI) but is never sent:
     * [ReportStore.pendingOldestFirst] skips it, otherwise one broken file would block the queue
     * for every other `pending` report. Defaults to `false` so older `state.json` files still parse.
     */
    val corrupt: Boolean = false,
    /**
     * The desktop rejected the package for good (`packageReject` without retry): the report stays
     * `pending` with the reason in [lastError], but automatic queue passes skip it, otherwise a
     * package of up to hundreds of MB would be resent on every connection. Retry only on user
     * request ([ReportStore.clearRejected]). Defaults to `false` so older `state.json` files still parse.
     */
    val rejected: Boolean = false,
    /**
     * The desktop (room code, else server host) the SDK was paired with when a package naming a
     * project (`ReportManifest.projectId`) was built; `null` when it names none. The project id
     * means something only to that desktop, and an older one rejects the field: delivered to any
     * other desktop, the package goes without it. Defaults to `null` so older `state.json` files still parse.
     */
    val projectRoom: String? = null,
)
