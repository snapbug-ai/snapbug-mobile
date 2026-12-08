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
         * Есть ли десктоп на том конце текущего соединения; читается после [connect].
         * `null` — транспорт доказывает пира сам (прямой WS, WebRTC DataChannel), и успешный
         * [connect] уже означает «подключено». Relay-WS открывается и в пустую комнату — там
         * присутствие десктопа видно только по control-кадрам relay или по первому сообщению.
         */
        val desktopPeerPresent: StateFlow<Boolean>? get() = null

    }

    open val client: Client? = null

    abstract val isInitialized: StateFlow<Boolean>

    /** Updates the server host and triggers reconnection. No-op in release builds. */
    open fun updateServerHost(host: String) {}
}
