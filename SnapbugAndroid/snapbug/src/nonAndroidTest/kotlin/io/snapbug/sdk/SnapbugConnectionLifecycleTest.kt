package io.snapbug.sdk

import io.snapbug.sdk.pairing.PairingSource
import io.snapbug.sdk.pairing.PairingState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SnapbugConnectionLifecycleTest {

    @Test
    fun reconnect_cancels_stale_retry_loop_before_it_restarts() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(
                listOf(
                    ConnectBehavior.Throw(RuntimeException("boom")),
                    ConnectBehavior.Block,
                )
            )
        )
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)

        snapbug.reconnect()
        runCurrent()
        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)
        assertTrue(client.maxConcurrentConnectCalls <= 1)

        snapbug.disconnect()
        runCurrent()
    }

    @Test
    fun updateServerHost_cancels_in_flight_connect_before_restarting() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(listOf(ConnectBehavior.Block, ConnectBehavior.Block)))
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)

        snapbug.updateServerHost("10.0.0.42")
        runCurrent()

        assertEquals("10.0.0.42", client.address)
        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)
        assertEquals(1, client.disconnectCalls)
        assertTrue(client.maxConcurrentConnectCalls <= 1)

        snapbug.disconnect()
        runCurrent()
    }

    @Test
    fun updateRelay_and_disconnect_do_not_leave_overlapping_jobs_alive() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(
                listOf(
                    ConnectBehavior.Throw(RuntimeException("boom")),
                    ConnectBehavior.Block,
                )
            )
        )
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)

        snapbug.updateRelay(relayHost = "relay.snapbug.ai", roomCode = "123456", serverHost = "192.168.1.2")
        runCurrent()

        assertEquals("relay.snapbug.ai", client.relayHost)
        assertEquals("123456", client.roomCode)
        assertEquals("192.168.1.2", client.address)
        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)
        assertEquals(1, client.disconnectCalls)

        snapbug.disconnect()
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(2, client.connectCalls)
        assertEquals(0, client.activeConnectCalls)
        assertTrue(client.maxConcurrentConnectCalls <= 1)
    }

    @Test
    fun stale_onClosed_callback_does_not_restart_superseded_session() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(listOf(ConnectBehavior.Block, ConnectBehavior.Block)))
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)

        val staleOnClosed = client.onClosedCallbacks.first()

        snapbug.reconnect()
        runCurrent()
        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)

        staleOnClosed()
        runCurrent()

        assertEquals(2, client.connectCalls)
        assertEquals(1, client.activeConnectCalls)
        assertTrue(client.maxConcurrentConnectCalls <= 1)

        snapbug.disconnect()
        runCurrent()
    }

    /**
     * The relay hands out a single mobile slot per room. When it is taken, the relay accepts the
     * socket and closes it at once, without ever delivering a message — indistinguishable from a
     * bad room code. The device must keep retrying: the slot frees up the moment the squatter
     * leaves, and the only other way back used to be an app restart.
     */
    @Test
    fun repeated_immediate_rejection_keeps_retrying_indefinitely() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(List(64) { ConnectBehavior.RejectAndReturn }))
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)

        // 3s + 6s + 12s + 24s + 48s + 60s… — ten minutes is far past the 60s backoff ceiling.
        advanceTimeBy(10 * 60_000)
        runCurrent()

        assertTrue(
            client.connectCalls >= 10,
            "expected the SDK to keep retrying a rejected room, got ${client.connectCalls} attempts",
        )
        // 3 + 6 + 12 + 24 + 48 s of backoff, then one attempt per minute: ~14 in ten minutes.
        // Materially more means several retry chains are running at once — against the relay
        // those evict each other from the room's single mobile slot and never settle.
        assertTrue(
            client.connectCalls <= 16,
            "retries must follow the backoff, got ${client.connectCalls} attempts in 10 minutes",
        )
        assertTrue(client.maxConcurrentConnectCalls <= 1, "retries must not overlap")

        snapbug.disconnect()
        runCurrent()
    }

    /**
     * A manually typed room code carries no environment, so the SDK tries the known relays in
     * turn. A rejection by the first one is not a failure to back off from — it is the signal to
     * try the next host straight away, while the user is still looking at the screen.
     */
    @Test
    fun rejection_switches_to_the_next_relay_host_without_waiting_for_the_backoff() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(
                listOf(ConnectBehavior.RejectAndReturn, ConnectBehavior.Succeed)
            ),
            untriedRelayHosts = 1,
        )
        val snapbug = createSnapbug(client, this)

        runCurrent()

        assertEquals(1, client.advanceRelayHostCalls)
        assertEquals(2, client.connectCalls, "the second host must be tried without a backoff delay")
        assertTrue(
            snapbug.connectionState.value is SnapbugConnectionState.Connected,
            "expected Connected on the second relay host, got ${snapbug.connectionState.value}",
        )

        snapbug.disconnect()
        runCurrent()
    }

    /**
     * When every known relay has refused the code, the user is owed an explanation — the
     * overlay only ever showed a coloured dot, so a wrong code and a wrong environment both
     * looked like nothing happening at all. Reported once per pairing attempt: the retry
     * loop keeps running for minutes, and a toast per round would be a nuisance.
     */
    @Test
    fun room_not_found_is_reported_once_after_every_relay_has_refused_the_code() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(List(64) { ConnectBehavior.RejectAndReturn }),
            untriedRelayHosts = 1,
        )
        val snapbug = createSnapbug(client, this)
        runCurrent()

        client.untriedRelayHosts = 1
        snapbug.updateRelay(relayHost = null, roomCode = "306049")
        runCurrent()

        assertEquals(
            SnapbugConnectionState.Error("Room not found", SnapbugConnectionError.RoomNotFound),
            snapbug.connectionState.value,
        )

        // Later rounds of the same doomed retry loop must not re-report it.
        advanceTimeBy(10 * 60_000)
        runCurrent()

        val state = snapbug.connectionState.value
        assertTrue(state is SnapbugConnectionState.Error, "expected an error state, got $state")
        assertEquals(
            SnapbugConnectionError.Unknown,
            (state as SnapbugConnectionState.Error).reason,
            "room-not-found must be reported once, not on every retry",
        )

        snapbug.disconnect()
        runCurrent()
    }

    /**
     * The connection state cannot carry this news: the retry that follows sets Connecting in
     * the same tick, and a StateFlow hands a collector only the latest value — the overlay
     * saw Connecting and never knew the code had been refused. Events are buffered instead.
     */
    @Test
    fun room_not_found_reaches_a_collector_even_though_the_state_moves_on_at_once() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(List(64) { ConnectBehavior.RejectAndReturn }),
            untriedRelayHosts = 1,
        )
        val snapbug = createSnapbug(client, this)
        val events = mutableListOf<SnapbugConnectionError>()
        val collector = launch { snapbug.connectionEvents.collect { events += it } }
        runCurrent()

        client.untriedRelayHosts = 1
        snapbug.updateRelay(relayHost = null, roomCode = "306049")
        runCurrent()

        assertEquals(listOf(SnapbugConnectionError.RoomNotFound), events)

        // The doomed retry loop must not turn the one-off warning into a stream of them.
        advanceTimeBy(10 * 60_000)
        runCurrent()
        assertEquals(listOf(SnapbugConnectionError.RoomNotFound), events)

        collector.cancel()
        snapbug.disconnect()
        runCurrent()
    }

    /**
     * A pairing restored at app start is not a claim the user just made: the desktop simply
     * not being up yet must not greet them with "check the code" on every launch.
     */
    @Test
    fun a_pairing_restored_at_startup_is_never_accused_of_being_the_wrong_code() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(List(64) { ConnectBehavior.RejectAndReturn }),
        )
        val snapbug = createSnapbug(client, this)

        runCurrent()
        advanceTimeBy(10 * 60_000)
        runCurrent()

        val state = snapbug.connectionState.value
        assertTrue(state is SnapbugConnectionState.Error, "expected an error state, got $state")
        assertEquals(SnapbugConnectionError.Unknown, (state as SnapbugConnectionState.Error).reason)

        snapbug.disconnect()
        runCurrent()
    }

    @Test
    fun a_newly_entered_room_code_can_report_room_not_found_again() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(List(64) { ConnectBehavior.RejectAndReturn }),
            untriedRelayHosts = 1,
        )
        val snapbug = createSnapbug(client, this)
        runCurrent()
        advanceTimeBy(10 * 60_000)
        runCurrent()

        client.untriedRelayHosts = 1
        snapbug.updateRelay(relayHost = null, roomCode = "306049")
        runCurrent()

        assertEquals(
            SnapbugConnectionState.Error("Room not found", SnapbugConnectionError.RoomNotFound),
            snapbug.connectionState.value,
        )

        snapbug.disconnect()
        runCurrent()
    }

    /** Once the room frees up, the recovered connection must report Connected. */
    @Test
    fun retry_after_rejection_recovers_when_the_room_frees_up() = runTest {
        val client = FakeClient(
            connectBehaviors = ArrayDeque(
                listOf(ConnectBehavior.RejectAndReturn, ConnectBehavior.RejectAndReturn, ConnectBehavior.Succeed)
            )
        )
        val snapbug = createSnapbug(client, this)

        runCurrent()
        advanceTimeBy(10 * 60_000)
        runCurrent()

        assertEquals(3, client.connectCalls)
        assertTrue(
            snapbug.connectionState.value is SnapbugConnectionState.Connected,
            "expected Connected after the room freed up, got ${snapbug.connectionState.value}",
        )

        snapbug.disconnect()
        runCurrent()
    }

    /**
     * Девайс в комнате-сироте: relay-WS открылся, а десктопа нет (демон после рестарта завёл
     * другую комнату). Зелёная точка тут — ложь, из-за которой «на iPad подключено, в
     * инспекторе пусто». Ждём пира на открытом сокете, не переподключаясь.
     */
    @Test
    fun relay_socket_to_an_empty_room_is_not_reported_as_connected() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(listOf(ConnectBehavior.Succeed)))
        client.desktopPeerPresent = MutableStateFlow(false)
        val snapbug = createSnapbug(client, this)

        runCurrent()
        advanceTimeBy(10 * 60_000)
        runCurrent()

        assertEquals(SnapbugConnectionState.Connecting, snapbug.connectionState.value)
        assertEquals(1, client.connectCalls, "an open socket waiting for the desktop must not be re-dialled")

        snapbug.disconnect()
        runCurrent()
    }

    /** Демон вернулся в ту же комнату после рестарта — без переподключения девайса. */
    @Test
    fun desktop_joining_leaving_and_returning_drives_the_state() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(listOf(ConnectBehavior.Succeed)))
        val presence = MutableStateFlow(false)
        client.desktopPeerPresent = presence
        val snapbug = createSnapbug(client, this)
        runCurrent()

        presence.value = true
        runCurrent()
        assertTrue(snapbug.connectionState.value is SnapbugConnectionState.Connected)

        presence.value = false
        runCurrent()
        assertEquals(SnapbugConnectionState.Connecting, snapbug.connectionState.value)

        presence.value = true
        runCurrent()
        assertTrue(snapbug.connectionState.value is SnapbugConnectionState.Connected)
        assertEquals(1, client.connectCalls)

        snapbug.disconnect()
        runCurrent()
    }

    @Test
    fun reconnect_after_disconnect_still_tears_down_transport_before_restarting() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque(listOf(ConnectBehavior.Block, ConnectBehavior.Block)))
        val snapbug = createSnapbug(client, this)

        runCurrent()
        assertEquals(1, client.connectCalls)

        snapbug.disconnect()
        snapbug.reconnect()
        runCurrent()

        assertEquals(2, client.connectCalls)
        assertEquals(1, client.disconnectCalls)
        assertEquals(1, client.activeConnectCalls)
        assertTrue(client.maxConcurrentConnectCalls <= 1)

        snapbug.disconnect()
        runCurrent()
    }

    @Test
    fun lobby_path_is_recorded_as_lobby_and_an_unpair_hands_the_phone_back() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque())
        val snapbug = createSnapbug(client, this)
        val sync = snapbug.attachLobby(client::pairing)

        sync.onBound("prod", "111111"); runCurrent()
        assertEquals(PairingState("prod", "111111", PairingSource.LOBBY), client.pairing())

        snapbug.updateRelay(relayHost = "dev", roomCode = "222222"); runCurrent()
        assertEquals(PairingState("dev", "222222", PairingSource.MANUAL), client.pairing())

        sync.onBound("prod", "333333"); runCurrent()
        assertEquals(PairingState("dev", "222222", PairingSource.MANUAL), client.pairing(), "manual wins")

        snapbug.updateRelay(relayHost = null, roomCode = null); runCurrent()
        assertEquals(PairingState("prod", "333333", PairingSource.LOBBY), client.pairing(), "lobby takes over")
    }

    @Test
    fun only_an_unpair_hands_over_to_the_lobby_not_a_typed_code() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque())
        val snapbug = createSnapbug(client, this)
        var handOvers = 0
        snapbug.onManualPairingCleared = { handOvers++ }

        snapbug.updateRelay(relayHost = null, roomCode = "123456"); runCurrent()
        assertEquals(0, handOvers)
        snapbug.updateRelay(relayHost = null, roomCode = null); runCurrent()
        assertEquals(1, handOvers)
    }

    @Test
    fun a_lobby_update_racing_a_manual_pairing_does_not_overwrite_it() = runTest {
        val client = FakeClient(connectBehaviors = ArrayDeque())
        val snapbug = createSnapbug(client, this)
        snapbug.updateRelay(relayHost = "dev", roomCode = "222222"); runCurrent()
        // The lobby's own pre-check saw a stale lobby pairing (QR scan landed right after it);
        // the re-check under the lifecycle lock must still refuse.
        var calls = 0
        val current = { if (calls++ == 0) PairingState("prod", "111111", PairingSource.LOBBY) else client.pairing() }
        val sync = snapbug.attachLobby(current)

        sync.onBound("prod", "333333"); runCurrent()

        assertTrue(calls >= 2, "the guard re-read the pairing")
        assertEquals(PairingState("dev", "222222", PairingSource.MANUAL), client.pairing())
    }

    private fun createSnapbug(client: FakeClient, scope: TestScope): Snapbug =
        Snapbug(
            scope = scope.backgroundScope,
            client = client,
            context = SnapbugContext(),
            serverAddressProvider = { client.address },
            plugins = emptyList(),
            updateRelayConfig = { relayHost, roomCode, serverHost, _, source ->
                client.updateRelay(relayHost, roomCode, source)
                serverHost?.let { client.address = it }
            },
            updateServerHostConfig = { host ->
                client.address = host
            },
        )

    private class FakeClient(
        private val connectBehaviors: ArrayDeque<ConnectBehavior>,
        var untriedRelayHosts: Int = 0,
    ) : SnapbugApp.Client {
        var address: String = "localhost"
        var relayHost: String? = null
        var roomCode: String? = null
        var advanceRelayHostCalls: Int = 0
        var connectCalls: Int = 0
        var disconnectCalls: Int = 0
        var activeConnectCalls: Int = 0
        var maxConcurrentConnectCalls: Int = 0
        val onClosedCallbacks = mutableListOf<() -> Unit>()
        override var desktopPeerPresent: StateFlow<Boolean>? = null

        override suspend fun connect(
            onClosed: () -> Unit,
            onMessageReceived: (message: String) -> Unit,
        ) {
            connectCalls += 1
            activeConnectCalls += 1
            maxConcurrentConnectCalls = maxOf(maxConcurrentConnectCalls, activeConnectCalls)
            onClosedCallbacks += onClosed

            try {
                when (val behavior = connectBehaviors.removeFirstOrNull() ?: ConnectBehavior.Block) {
                    is ConnectBehavior.Throw -> throw behavior.error
                    ConnectBehavior.Block -> awaitCancellation()
                    // The relay closed the session at once; the transport's connect() then returns.
                    ConnectBehavior.RejectAndReturn -> onClosed()
                    // Channel established; the transport hands control back to the caller.
                    ConnectBehavior.Succeed -> Unit
                }
            } finally {
                activeConnectCalls -= 1
            }
        }

        override suspend fun disconnect() {
            disconnectCalls += 1
        }

        override fun advanceRelayHostCandidate(): Boolean {
            advanceRelayHostCalls += 1
            if (untriedRelayHosts <= 0) return false
            untriedRelayHosts -= 1
            return true
        }

        var source: PairingSource = PairingSource.MANUAL

        fun updateRelay(relayHost: String?, roomCode: String?, source: PairingSource = PairingSource.MANUAL) {
            this.relayHost = relayHost
            this.roomCode = roomCode
            this.source = source
        }

        /** Like SnapbugClient.currentPairing: a bare code gets a candidate host. */
        fun pairing(): PairingState? = roomCode?.let { PairingState(relayHost ?: "prod", it, source) }
    }

    private sealed interface ConnectBehavior {
        data object Block : ConnectBehavior
        data object RejectAndReturn : ConnectBehavior
        data object Succeed : ConnectBehavior
        data class Throw(val error: Throwable) : ConnectBehavior
    }
}
