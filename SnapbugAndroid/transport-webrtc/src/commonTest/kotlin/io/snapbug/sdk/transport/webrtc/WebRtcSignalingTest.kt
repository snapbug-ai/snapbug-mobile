package io.snapbug.sdk.transport.webrtc

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebRtcSignalingTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `send queues message until signaling session opens`() {
        val signaling = WebRtcSignaling(json)
        val sentTexts = mutableListOf<String>()

        signaling.send(
            SignalingMsg(
                webrtcSignaling = true,
                type = "offer",
                sdp = "test-sdp",
            )
        )

        assertEquals(emptyList(), sentTexts)

        signaling.attachSessionForTest(
            object : WebRtcSignalingSession {
                override fun sendText(text: String) {
                    sentTexts += text
                }

                override fun sendBinary(bytes: ByteArray) = Unit

                override fun close() = Unit
            }
        )

        assertEquals(
            listOf("""{"_webrtc_signaling":true,"type":"offer","sdp":"test-sdp"}"""),
            sentTexts,
        )
    }

    @Test
    fun `send writes immediately after signaling session opens`() {
        val signaling = WebRtcSignaling(json)
        val sentTexts = mutableListOf<String>()

        signaling.attachSessionForTest(
            object : WebRtcSignalingSession {
                override fun sendText(text: String) {
                    sentTexts += text
                }

                override fun sendBinary(bytes: ByteArray) = Unit

                override fun close() = Unit
            }
        )

        signaling.send(
            SignalingMsg(
                webrtcSignaling = true,
                type = "ice",
                candidate = "candidate",
                sdpMid = "0",
                sdpMLineIndex = 0,
            )
        )

        assertEquals(
            listOf("""{"_webrtc_signaling":true,"type":"ice","candidate":"candidate","sdpMid":"0","sdpMLineIndex":0}"""),
            sentTexts,
        )
    }

    @Test
    fun `peerConnected toggles from relay control messages`() {
        val signaling = WebRtcSignaling(json)

        assertFalse(signaling.peerConnected.value)

        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop"}""")
        assertTrue(signaling.peerConnected.value)

        signaling.onRawTextForTest("""{"_relay":"peerDisconnected","role":"desktop"}""")
        assertFalse(signaling.peerConnected.value)
    }

    @Test
    fun `peerWebrtcCapable is unknown until a peer connects`() {
        val signaling = WebRtcSignaling(json)

        assertEquals(null, signaling.peerWebrtcCapable.value)
    }

    @Test
    fun `peerWebrtcCapable reflects the webrtc flag in peerConnected`() {
        val signaling = WebRtcSignaling(json)

        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop","webrtc":false}""")
        assertEquals(false, signaling.peerWebrtcCapable.value)

        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop","webrtc":true}""")
        assertEquals(true, signaling.peerWebrtcCapable.value)
    }

    @Test
    fun `peerWebrtcCapable defaults to true when the flag is absent for legacy relay`() {
        val signaling = WebRtcSignaling(json)

        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop"}""")
        assertEquals(true, signaling.peerWebrtcCapable.value)
    }

    @Test
    fun `disconnect closes the http client even when no session was established`() {
        val signaling = WebRtcSignaling(json)
        assertTrue(signaling.httpClientActiveForTest)

        signaling.disconnect()

        assertFalse(signaling.httpClientActiveForTest)
    }

    @Test
    fun `disconnect closes the http client with an attached session`() {
        val signaling = WebRtcSignaling(json)
        var sessionClosed = false
        signaling.attachSessionForTest(
            object : WebRtcSignalingSession {
                override fun sendText(text: String) = Unit
                override fun sendBinary(bytes: ByteArray) = Unit
                override fun close() {
                    sessionClosed = true
                }
            }
        )

        signaling.disconnect()

        assertTrue(sessionClosed)
        assertFalse(signaling.httpClientActiveForTest)
    }

    @Test
    fun `relay file frames use active signaling session`() {
        val signaling = WebRtcSignaling(json)
        val sentTexts = mutableListOf<String>()
        val sentBinaries = mutableListOf<ByteArray>()

        signaling.attachSessionForTest(
            object : WebRtcSignalingSession {
                override fun sendText(text: String) {
                    sentTexts += text
                }

                override fun sendBinary(bytes: ByteArray) {
                    sentBinaries += bytes
                }

                override fun close() = Unit
            }
        )

        signaling.sendRawText("""{"_relay":"fileUpload","requestId":"rec-1","remotePath":"screenshot.jpg"}""")
        signaling.sendRawBinary(byteArrayOf(1, 2, 3))

        assertEquals(
            listOf("""{"_relay":"fileUpload","requestId":"rec-1","remotePath":"screenshot.jpg"}"""),
            sentTexts,
        )
        assertEquals(listOf(byteArrayOf(1, 2, 3).toList()), sentBinaries.map(ByteArray::toList))
    }

    /**
     * A relay that refuses the room closes the socket right away. The transport has to hear
     * about it, otherwise every wrong guess costs the full ten-second connect timeout.
     */
    @Test
    fun `session end is visible to the transport`() {
        val signaling = WebRtcSignaling(json)
        assertFalse(signaling.sessionEnded.value)

        signaling.markSessionEnded()

        assertTrue(signaling.sessionEnded.value)
        assertFalse(signaling.peerConnected.value)
    }

    @Test
    fun `signaling ending mid-negotiation fails the attempt but leaves an open channel alone`() {
        assertEquals(
            TransportState.FAILED,
            transportStateAfterSignalingEnd(TransportState.CONNECTING),
        )
        // Signaling is only needed to negotiate; an open DataChannel outlives it.
        assertEquals(
            TransportState.CONNECTED,
            transportStateAfterSignalingEnd(TransportState.CONNECTED),
        )
    }

    /**
     * Десктоп без своего DataChannel отвечает по relay WS. Такой ответ плагина обязан дойти до
     * транспорта; сигнальные и управляющие сообщения relay — нет.
     */
    @Test
    fun `plugin messages over relay go to relayMessages and control messages do not`() = runTest {
        val signaling = WebRtcSignaling(json)
        val received = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            signaling.relayMessages.collect { received += it }
        }
        val ack = """{"plugin":"debugFeedback","method":"packageAck","body":"{}"}"""

        signaling.onRawTextForTest("""{"_relay":"ping"}""")
        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop"}""")
        signaling.onRawTextForTest("""{"_webrtc_signaling":true,"type":"answer","sdp":"x"}""")
        signaling.onRawTextForTest("not json")
        signaling.onRawTextForTest(ack)
        // Коллектор на тестовом диспетчере: отдаём ему ход, он выбирает весь буфер.
        yield()

        assertEquals(listOf(ack), received)
        collector.cancel()
        signaling.disconnect()
    }

    /**
     * SNA-79: the relay's join/leave frames for the desktop reach the transport as events, and
     * the end of OUR signaling socket does not pose as the desktop leaving.
     */
    @Test
    fun `desktop joining and leaving are reported as peer events`() = runTest {
        val signaling = WebRtcSignaling(json)
        val events = mutableListOf<PeerEvent>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            signaling.peerEvents.collect { events += it }
        }

        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop","webrtc":true}""")
        signaling.onRawTextForTest("""{"_relay":"pong","ts":1}""")
        signaling.onRawTextForTest("""{"_relay":"peerDisconnected","role":"desktop"}""")
        signaling.onRawTextForTest("""{"_relay":"peerConnected","role":"desktop","webrtc":true}""")
        signaling.markSessionEnded()
        yield()

        assertEquals(listOf(PeerEvent.JOINED, PeerEvent.LEFT, PeerEvent.JOINED), events)
        collector.cancel()
        signaling.disconnect()
    }

    /**
     * SNA-79: after a daemon restart the open channel points at a dead answerer. Any change of
     * the desktop session drops it so the SDK reconnects and offers to the new answerer.
     */
    @Test
    fun `an open channel is dropped when its desktop leaves or is replaced`() {
        assertEquals(TransportState.DISCONNECTED, transportStateAfterPeerEvent(TransportState.CONNECTED, PeerEvent.LEFT))
        assertEquals(TransportState.DISCONNECTED, transportStateAfterPeerEvent(TransportState.CONNECTED, PeerEvent.JOINED))
        // The desktop left mid-negotiation: nobody will answer the offer.
        assertEquals(TransportState.FAILED, transportStateAfterPeerEvent(TransportState.CONNECTING, PeerEvent.LEFT))
        // The desktop joining is how every negotiation starts.
        assertEquals(TransportState.CONNECTING, transportStateAfterPeerEvent(TransportState.CONNECTING, PeerEvent.JOINED))
        assertEquals(TransportState.FAILED, transportStateAfterPeerEvent(TransportState.FAILED, PeerEvent.LEFT))
    }
}
