package io.snapbug.sdk.pairing

import io.snapbug.sdk.websocket.SnapbugWebSocketClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LobbyConnectorTest {
    private val id = LobbyIdentity("dev 1", "Pixel 8", "Initech", "com.initech.app", "android")

    /** One scripted session per connect: messages to deliver, then close. */
    private class ScriptedSocket(private val sessions: ArrayDeque<List<String>?>, val urls: MutableList<String>) : SnapbugWebSocketClient {
        override suspend fun connect(address: String, port: Int, onMessageReceived: (String) -> Unit, onClosed: () -> Unit) = error("unused")
        override suspend fun connectUrl(url: String, onMessageReceived: (String) -> Unit, onClosed: () -> Unit) {
            urls += url
            val script = sessions.removeFirstOrNull() ?: throw CancellationException("script over")
            script.forEach(onMessageReceived)
            onClosed()
        }
        override suspend fun sendPendingMessages() {}
        override suspend fun sendMessage(message: String) = false
        override fun queuedBytes(): Long = 0L
        override suspend fun sendBinaryFrame(bytes: ByteArray): Boolean = false
        override suspend fun disconnect() {}
    }

    @Test fun `url carries key and identity - url-encoded`() {
        val url = buildLobbyUrl("license.snapbug.ai", "sb_pub_x", id)
        assertTrue(url.startsWith("wss://license.snapbug.ai/lobby?role=mobile&key=sb_pub_x&deviceId=dev%201"))
        assertTrue(buildLobbyUrl("localhost:8090", "k", id).startsWith("ws://"))
    }

    @Test fun `parses states`() {
        assertEquals(LobbyState.Waiting, parseLobbyState("""{"state":"waiting"}"""))
        assertEquals(LobbyState.Bound("123456"), parseLobbyState("""{"state":"bound","room":"123456"}"""))
        assertEquals(null, parseLobbyState("""{"state":"bound","room":"x"}"""))
        assertEquals(null, parseLobbyState("junk"))
    }

    @Test fun `rejection without any state moves to the next host - bound reports host and room`() = runTest {
        val urls = mutableListOf<String>()
        val sessions = ArrayDeque<List<String>?>(listOf(emptyList(), listOf("""{"state":"bound","room":"111111"}""")))
        val bound = mutableListOf<Pair<String, String>>()
        val job = launch {
            try {
                LobbyConnector("sb_pub_x", id, listOf("prod", "dev"), { ScriptedSocket(sessions, urls) }, { h, r -> bound += h to r }, pause = {}).run()
            } catch (_: CancellationException) {
                // ScriptedSocket signals "script over" by throwing; the connector does not
                // catch CancellationException itself, so it propagates out of run() here.
            }
        }
        job.join()
        assertTrue(urls[0].contains("//prod/") && urls[1].contains("//dev/"))
        assertEquals(listOf("dev" to "111111"), bound)
    }

    @Test fun `same room is reported once - a new room again`() = runTest {
        val urls = mutableListOf<String>()
        val sessions = ArrayDeque<List<String>?>(listOf(
            listOf("""{"state":"bound","room":"111111"}"""),
            listOf("""{"state":"bound","room":"111111"}""", """{"state":"bound","room":"222222"}"""),
        ))
        val bound = mutableListOf<String>()
        val job = launch {
            try {
                LobbyConnector("k", id, listOf("prod"), { ScriptedSocket(sessions, urls) }, { _, r -> bound += r }, pause = {}).run()
            } catch (_: CancellationException) {
            }
        }
        job.join()
        assertEquals(listOf("111111", "222222"), bound)
        assertTrue(urls.all { it.contains("//prod/") }, "a host that answered is pinned")
    }

    @Test fun `waiting after bound reports a release once - then a new bound again`() = runTest {
        val urls = mutableListOf<String>()
        val sessions = ArrayDeque<List<String>?>(listOf(
            listOf("""{"state":"waiting"}"""),
            listOf("""{"state":"bound","room":"111111"}""", """{"state":"waiting"}""", """{"state":"waiting"}"""),
            listOf("""{"state":"waiting"}""", """{"state":"bound","room":"111111"}"""),
        ))
        val events = mutableListOf<String>()
        val job = launch {
            try {
                LobbyConnector(
                    "k", id, listOf("prod"), { ScriptedSocket(sessions, urls) },
                    onBound = { _, r -> events += "bound:$r" }, onWaiting = { events += "waiting" }, pause = {},
                ).run()
            } catch (_: CancellationException) {
            }
        }
        job.join()
        // The first `waiting` (never bound) is not a release; the same room after a release is news.
        assertEquals(listOf("bound:111111", "waiting", "bound:111111"), events)
    }

    @Test fun `presence - offline only after a full unanswered round - then waiting and bound`() = runTest {
        val urls = mutableListOf<String>()
        val sessions = ArrayDeque<List<String>?>(listOf(
            emptyList(), emptyList(), // prod and dev both silent: one full round
            emptyList(),              // prod silent again — dev may still know the key, not offline yet
            listOf("""{"state":"waiting"}""", """{"state":"bound","room":"111111"}"""),
        ))
        val presence = mutableListOf<LobbyPresence>()
        val job = launch {
            try {
                LobbyConnector(
                    "k", id, listOf("prod", "dev"), { ScriptedSocket(sessions, urls) },
                    onBound = { _, _ -> }, onPresence = { presence += it }, pause = {},
                ).run()
            } catch (_: CancellationException) {
            }
        }
        job.join()
        assertEquals(
            listOf(LobbyPresence.OFFLINE, LobbyPresence.WAITING, LobbyPresence.BOUND, LobbyPresence.OFFLINE),
            presence,
        )
    }

    /** The client as LobbyPairingSync sees it: lobby updates record LOBBY, manual ones MANUAL. */
    private class FakePairing(var state: PairingState? = null) {
        val updates = mutableListOf<Pair<String?, String?>>()
        fun lobbyUpdate(h: String?, r: String?) {
            updates += h to r
            state = if (h != null && r != null) PairingState(h, r, PairingSource.LOBBY) else null
        }
        fun sync() = LobbyPairingSync({ state }, ::lobbyUpdate)
    }

    @Test fun `a release clears only the pairing the lobby assigned`() {
        val p = FakePairing()
        val sync = p.sync()

        sync.onBound("prod", "111111")
        assertEquals(listOf<Pair<String?, String?>>("prod" to "111111"), p.updates)
        sync.onBound("prod", "111111")
        assertEquals(1, p.updates.size, "an unchanged pairing is not re-applied")

        sync.onWaiting()
        assertEquals(null to null, p.updates.last())
        assertEquals(null, p.state)

        // A manual QR pairing made after the lobby assignment survives a later release.
        sync.onBound("prod", "222222")
        p.state = PairingState("dev", "333333")
        val before = p.updates.size
        sync.onWaiting()
        assertEquals(before, p.updates.size)
        assertEquals(PairingState("dev", "333333"), p.state)

        // No assignment in this process: nothing to undo.
        val fresh = FakePairing(PairingState("prod", "444444", PairingSource.LOBBY))
        fresh.sync().onWaiting()
        assertEquals(emptyList(), fresh.updates)
    }

    @Test fun `a lobby pairing follows a new bound room`() {
        val p = FakePairing(PairingState("prod", "111111", PairingSource.LOBBY))
        p.sync().onBound("prod", "222222")
        assertEquals(PairingState("prod", "222222", PairingSource.LOBBY), p.state)
    }

    @Test fun `a manual pairing ignores the lobby - also after a restart`() {
        val manual = PairingState("dev", "333333", PairingSource.MANUAL)
        val logs = mutableListOf<String>()
        val p = FakePairing(manual)
        val sync = LobbyPairingSync({ p.state }, p::lobbyUpdate, log = { logs += it })
        sync.onBound("prod", "111111")
        sync.onBound("prod", "222222")
        sync.onWaiting()
        assertEquals(emptyList(), p.updates)
        assertEquals(manual, p.state)
        assertEquals(1, logs.size, "logged once, not on every bound")

        // Restart: a fresh sync reads the manual source persisted with the pairing.
        val store = object : PairingStore {
            var v: String? = null
            override fun read() = v
            override fun write(value: String?) { v = value }
        }
        PairingPersistence(store).save("dev", "333333", PairingSource.MANUAL)
        val restarted = FakePairing(PairingPersistence(store).load())
        restarted.sync().onBound("prod", "111111")
        assertEquals(emptyList(), restarted.updates)

        // Old JSON (before the lobby) has no source → manual as well.
        store.v = """{"relayHost":"dev","roomCode":"333333"}"""
        val legacy = FakePairing(PairingPersistence(store).load())
        legacy.sync().onBound("prod", "111111")
        assertEquals(emptyList(), legacy.updates)
    }

    @Test fun `clearing the manual pairing hands the phone to the lobby`() {
        val p = FakePairing(PairingState("dev", "333333", PairingSource.MANUAL))
        val sync = p.sync()
        sync.onBound("prod", "111111")
        assertEquals(emptyList(), p.updates)

        // updateRelay(null, null): the connector won't repeat an unchanged room, so the sync
        // applies the assignment it already holds.
        p.state = null
        sync.onManualCleared()
        assertEquals(PairingState("prod", "111111", PairingSource.LOBBY), p.state)

        // …and the next bound applies normally.
        sync.onBound("prod", "222222")
        assertEquals(PairingState("prod", "222222", PairingSource.LOBBY), p.state)
    }

    @Test fun `clearing a manual pairing with no lobby assignment does nothing`() {
        val p = FakePairing()
        p.sync().onManualCleared()
        assertEquals(emptyList(), p.updates)
    }
}
