package io.snapbug.sdk

import kotlinx.coroutines.flow.StateFlow

abstract class SnapbugApp {
    lateinit var context: SnapbugContext

    companion object {
        var instance: SnapbugApp? = null
            get() = field ?: error("SnapbugApp is not initialized")
            internal set
    }

    interface Client {

        @Throws(Throwable::class)
        suspend fun connect(
            onClosed: () -> Unit,
            onMessageReceived: (message: String) -> Unit
        )

        suspend fun disconnect()

        /**
         * Points the current room code at the next untried relay host, returning `true` when
         * there was one. A manually typed six-digit code does not say which relay minted it,
         * so a rejection is a cue to try the next host at once rather than to back off.
         */
        fun advanceRelayHostCandidate(): Boolean = false

        /**
         * Settles on the relay host currently in use: the session proved it is the right one,
         * so a later disconnect must reconnect to it instead of resuming the search.
         */
        fun pinRelayHostCandidate() {}

        /**
         * Whether there is a desktop at the other end of the current connection; read after [connect].
         * `null` means the transport proves the peer itself (direct WS, WebRTC DataChannel), and a successful
         * [connect] already means "connected". A relay WS also opens into an empty room, where
         * desktop presence is visible only through relay control frames or the first message.
         */
        val desktopPeerPresent: StateFlow<Boolean>? get() = null

    }

    open val client: Client? = null

    abstract val isInitialized: StateFlow<Boolean>

    /** Updates the server host and triggers reconnection. No-op in release builds. */
    open fun updateServerHost(host: String) {}
}
