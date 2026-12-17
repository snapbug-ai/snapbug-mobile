package io.snapbug.sdk.plugins.debugfeedback

/**
 * Desktop response to a `.snapbug` package transfer (`packageAccept` / `packageAck` / `packageReject`).
 * Matched to the transfer by the ([reportId], [transferId]) pair: the device generates [transferId]
 * anew for every attempt, so a late response to a previous attempt for the same report
 * cannot be mistaken for a response to the current one.
 */
sealed interface PackageResponse {
    val reportId: String
    val transferId: String

    /** The desktop is ready to accept chunks starting at [offset] (resume means a non-zero offset). Not terminal. */
    data class Accept(
        override val reportId: String,
        override val transferId: String,
        val offset: Long,
    ) : PackageResponse

    /** The package was accepted in full; [taskId] is the task created on the desktop. Terminal. */
    data class Ack(
        override val reportId: String,
        override val transferId: String,
        val taskId: String,
    ) : PackageResponse

    /** The package was rejected; with [restart] = true the transfer should be retried once from scratch. Terminal. */
    data class Reject(
        override val reportId: String,
        override val transferId: String,
        val reason: String,
        val restart: Boolean,
    ) : PackageResponse
}
