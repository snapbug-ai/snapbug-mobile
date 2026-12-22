@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.snapbug.sdk.plugins.debugfeedback

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.core.SnapbugMessageSender
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveDictationTest {

    private class Sent(val method: String, val body: String)

    private class FakeSender(var failing: Boolean = false) : SnapbugMessageSender {
        val sent = mutableListOf<Sent>()
        override suspend fun send(plugin: String, method: String, body: String) {
            check(plugin == Protocol.FromDevice.DebugFeedback.Plugin)
            if (failing) error("no transport")
            sent += Sent(method, body)
        }
        override suspend fun sendPendingMessages() = Unit
        fun methods() = sent.map { it.method }
        fun audio() = sent.filter { it.method == Protocol.FromDevice.DebugFeedback.Method.DictationAudio }
            .map { Json.parseToJsonElement(it.body).jsonObject }
    }

    private fun pcm(bytes: Int) = ByteArray(bytes) { (it % 7).toByte() }

    @Test
    fun audioGoesOutInNumberedChunksAndStopAfterTheTail() = runTest {
        val sender = FakeSender()
        val channel = ProtocolDictationChannel(sender)
        val session = LiveDictationSession("s1", channel, this, lang = "ru")
        session.feed(pcm(3_200))
        session.feed(pcm(3_200))
        session.feed(pcm(3_200)) // 9 600 bytes: one full chunk, 1 600 left over
        runCurrent()
        val start = Json.parseToJsonElement(sender.sent.first().body).jsonObject
        assertEquals(Protocol.FromDevice.DebugFeedback.Method.DictationStart, sender.sent.first().method)
        assertEquals("s1", start["sessionId"]!!.jsonPrimitive.content)
        assertEquals("ru", start["lang"]!!.jsonPrimitive.content)
        assertEquals(1, sender.audio().size)

        val result = async { session.finish() }
        runCurrent()
        val audio = sender.audio()
        assertEquals(listOf(0L, 1L), audio.map { it["seq"]!!.jsonPrimitive.long })
        assertEquals(
            listOf(DICTATION_CHUNK_BYTES, 1_600),
            audio.map { kotlin.io.encoding.Base64.decode(it["pcm"]!!.jsonPrimitive.content).size },
        )
        assertEquals(Protocol.FromDevice.DebugFeedback.Method.DictationStop, sender.methods().last())

        channel.onDictationText("""{"sessionId":"s1","committed":"привет мир","partial":"","final":true}""")
        runCurrent()
        assertEquals("привет мир", result.await())
    }

    @Test
    fun blankLangIsOmittedFromStart() = runTest {
        val sender = FakeSender()
        LiveDictationSession("s1", ProtocolDictationChannel(sender), this, lang = " ").discard()
        runCurrent()
        assertFalse(sender.sent.first().body.contains("lang"))
    }

    @Test
    fun textFollowsCommittedAndPartialOfItsOwnSession() = runTest {
        val channel = ProtocolDictationChannel(FakeSender())
        val session = LiveDictationSession("s1", channel, this)
        runCurrent()
        channel.onDictationText("""{"sessionId":"s1","committed":"","partial":"при","final":false}""")
        runCurrent()
        assertEquals("при", session.text.value)
        channel.onDictationText("""{"sessionId":"other","committed":"чужое","partial":"","final":false}""")
        runCurrent()
        assertEquals("при", session.text.value)
        channel.onDictationText("""{"sessionId":"s1","committed":"привет","partial":"мир","final":false}""")
        runCurrent()
        assertEquals("привет мир", session.text.value)
        session.discard()
    }

    @Test
    fun finalWithinTenSecondsAfterStopIsUsed() = runTest {
        val channel = ProtocolDictationChannel(FakeSender())
        val session = LiveDictationSession("s1", channel, this)
        session.feed(pcm(100))
        val result = async { finishVoiceNote(session) { "from file" } }
        advanceTimeBy(9_000)
        channel.onDictationText("""{"sessionId":"s1","committed":"готово","partial":"","final":true}""")
        runCurrent()
        assertEquals("готово", result.await())
    }

    @Test
    fun noFinalWithinTenSecondsFallsBackToTheFile() = runTest {
        val channel = ProtocolDictationChannel(FakeSender())
        val session = LiveDictationSession("s1", channel, this)
        var fellBack = false
        val result = async { finishVoiceNote(session, onFallback = { fellBack = true }) { "from file" } }
        advanceTimeBy(DICTATION_FINAL_TIMEOUT_MS + 1)
        assertEquals("from file", result.await())
        assertTrue(fellBack)
    }

    @Test
    fun unavailableStopsTheAudioAndFallsBackAtOnce() = runTest {
        val sender = FakeSender()
        val channel = ProtocolDictationChannel(sender)
        val session = LiveDictationSession("s1", channel, this)
        runCurrent()
        channel.onDictationText("""{"sessionId":"s1","committed":"","partial":"","final":false,"unavailable":"model_downloading","percent":40}""")
        runCurrent()
        session.feed(pcm(DICTATION_CHUNK_BYTES * 2))
        runCurrent()
        assertTrue(sender.audio().isEmpty())
        assertEquals("from file", finishVoiceNote(session) { "from file" })
        assertEquals(0L, currentTime)
        assertFalse(Protocol.FromDevice.DebugFeedback.Method.DictationStop in sender.methods())
    }

    @Test
    fun errorFallsBackEvenWithCommittedText() = runTest {
        val channel = ProtocolDictationChannel(FakeSender())
        val session = LiveDictationSession("s1", channel, this)
        runCurrent()
        channel.onDictationText("""{"sessionId":"s1","committed":"half","partial":"","final":false,"error":"seq_gap"}""")
        runCurrent()
        assertEquals("from file", finishVoiceNote(session) { "from file" })
    }

    @Test
    fun aFailedSendFallsBack() = runTest {
        val session = LiveDictationSession("s1", ProtocolDictationChannel(FakeSender(failing = true)), this)
        session.feed(pcm(DICTATION_CHUNK_BYTES))
        assertNull(session.finish())
        assertEquals(0L, currentTime)
    }

    @Test
    fun withoutALiveSessionTheFileIsTranscribed() = runTest {
        var fellBack = false
        assertEquals("file", finishVoiceNote(null, onFallback = { fellBack = true }) { "file" })
        assertFalse(fellBack)
    }

    @Test
    fun discardSendsStopAndNoMoreAudio() = runTest {
        val sender = FakeSender()
        val session = LiveDictationSession("s1", ProtocolDictationChannel(sender), this)
        session.feed(pcm(1_000))
        session.discard()
        session.feed(pcm(DICTATION_CHUNK_BYTES))
        runCurrent()
        assertEquals(
            listOf(Protocol.FromDevice.DebugFeedback.Method.DictationStart, Protocol.FromDevice.DebugFeedback.Method.DictationStop),
            sender.methods(),
        )
    }

    @Test
    fun malformedTextIsIgnored() = runTest {
        val channel = ProtocolDictationChannel(FakeSender())
        val session = LiveDictationSession("s1", channel, this)
        runCurrent()
        channel.onDictationText("not json")
        runCurrent()
        channel.onDictationText("""{"sessionId":"s1","partial":"ok","percent":3}""")
        runCurrent()
        assertEquals("ok", session.text.value)
        session.discard()
    }

    @Test
    fun pluginRoutesDictationTextToTheChannel() = runTest {
        val sender = FakeSender()
        val plugin = SnapbugDebugFeedbackPluginImpl(
            sender = sender,
            fileSender = object : io.snapbug.sdk.core.SnapbugFileSender {
                @io.snapbug.sdk.dsl.SnapbugMarker
                override suspend fun send(file: io.snapbug.sdk.SnapbugFile, infos: io.snapbug.sdk.model.SnapbugFileInfo) = Unit
            },
            binarySender = object : io.snapbug.sdk.core.SnapbugBinarySender {
                override suspend fun sendBinaryFrame(bytes: ByteArray) = true
                override fun transportEpoch() = 0L
            },
            coroutineScope = this,
            deviceInfo = { null },
        )
        val session = LiveDictationSession("s1", plugin.dictation, this)
        runCurrent()
        plugin.onMessageReceived(
            Protocol.ToDevice.DebugFeedback.Method.DictationText,
            """{"sessionId":"s1","committed":"a","partial":"b","final":false}""",
        )
        runCurrent()
        assertEquals("a b", session.text.value)
        session.discard()
    }

    @Test
    fun joinSkipsEmptyParts() {
        assertEquals("", joinDictation(" ", ""))
        assertEquals("a", joinDictation("a", ""))
        assertEquals("b", joinDictation("", "b"))
    }
}
