@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.plugins.debugfeedback.DictationChannel
import io.snapbug.sdk.plugins.debugfeedback.DictationTextBody
import io.snapbug.sdk.plugins.debugfeedback.LiveDictationSession
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DictationControllerTest {

    private class FakeChannel : DictationChannel {
        val flow = MutableSharedFlow<DictationTextBody>(extraBufferCapacity = 64)
        override val texts = flow
        val stopped = mutableListOf<String>()
        override suspend fun start(sessionId: String, lang: String?) = Unit
        override suspend fun audio(sessionId: String, seq: Long, pcm: ByteArray) = Unit
        override suspend fun stop(sessionId: String) {
            stopped += sessionId
        }

        fun say(committed: String, partial: String = "", final: Boolean = false, unavailable: String? = null) {
            flow.tryEmit(DictationTextBody(SESSION, committed, partial, final, unavailable = unavailable))
        }
    }

    private class FakeRecorder(var startOk: Boolean = true, var produces: Boolean = true) : DictationRecorder {
        var recording = false
        var cancelled = 0
        var onPcm: ((ByteArray) -> Unit)? = null
        var files = 0
        override fun start(onPcm: ((ByteArray) -> Unit)?): Boolean {
            if (!startOk) return false
            recording = true
            this.onPcm = onPcm
            return true
        }

        override fun stop(): String? {
            recording = false
            return if (produces) "note${++files}.m4a" else null
        }

        override fun cancel() {
            recording = false
            cancelled++
        }

        override fun level(): Float = 0.5f
    }

    private class Harness(
        scope: TestScope,
        connected: Boolean = true,
        live: Boolean = true,
        keepAudio: Boolean = false,
        typed: String = "",
        val fileText: String = "from file",
        val recorder: FakeRecorder = FakeRecorder(),
    ) {
        val channel = FakeChannel()
        var field = typed
        val deleted = mutableListOf<String>()
        val transcribed = mutableListOf<String>()
        var startFailures = 0
        val noText = mutableListOf<String?>()
        var session: LiveDictationSession? = null

        val controller = DictationController(
            scope = scope,
            recorder = recorder,
            read = { field },
            write = { field = it },
            startLive = {
                if (live && connected) LiveDictationSession(SESSION, channel, scope).also { session = it } else null
            },
            connected = { connected },
            transcribeFile = { path ->
                transcribed += path
                fileText
            },
            deleteFile = { deleted += it },
            keepAudio = keepAudio,
            onStartFailed = { startFailures++ },
            onNoText = { noText += it },
            maxMs = 2_000,
            pollMs = 100,
            timeSource = scope.testScheduler.timeSource,
        )
    }

    @Test
    fun liveTextFollowsTheTypedTextAndTheFinalStays() = runTest {
        val h = Harness(this, typed = "Typed")
        assertTrue(h.controller.start())
        runCurrent()
        assertTrue(h.controller.state.value.locked)
        h.channel.say("one", partial = "two")
        runCurrent()
        assertEquals("Typed\none two", h.field)

        h.controller.stop()
        runCurrent()
        assertTrue(h.controller.state.value.transcribing)
        h.channel.say("one two three", final = true)
        advanceUntilIdle()

        assertEquals("Typed\none two three", h.field)
        assertEquals(listOf(SESSION), h.channel.stopped)
        assertTrue(h.transcribed.isEmpty())
        assertEquals(listOf("note1.m4a"), h.deleted, "a text field does not keep the recording")
        assertFalse(h.controller.state.value.transcribing)
        assertFalse(h.controller.state.value.locked)
    }

    @Test
    fun unavailableLiveFallsBackToTheWholeFileAfterTheTypedText() = runTest {
        val h = Harness(this, typed = "Typed")
        h.controller.start()
        runCurrent()
        h.channel.say("partial words")
        runCurrent()
        h.controller.stop()
        runCurrent()
        h.channel.say("", unavailable = "model")
        advanceUntilIdle()

        assertEquals(listOf("note1.m4a"), h.transcribed)
        assertEquals("Typed\nfrom file", h.field)
    }

    @Test
    fun withoutConnectionNothingIsTranscribedAndTheSheetKeepsTheAudio() = runTest {
        val h = Harness(this, connected = false, keepAudio = true, typed = "Typed")
        h.controller.start()
        advanceTimeBy(1_050)
        h.controller.stop()
        advanceUntilIdle()

        assertEquals("Typed", h.field)
        assertTrue(h.transcribed.isEmpty())
        assertEquals("note1.m4a", h.controller.state.value.audioPath)
        assertEquals(1, h.controller.state.value.audioSeconds)
        assertEquals("note1.m4a", h.controller.takeAudio())
        assertNull(h.controller.state.value.audioPath)
        h.controller.discard()
        assertTrue(h.deleted.isEmpty(), "audio taken for the report is not deleted")
    }

    @Test
    fun withoutConnectionATextFieldDropsTheRecording() = runTest {
        val h = Harness(this, connected = false)
        h.controller.start()
        h.controller.stop()
        advanceUntilIdle()
        assertEquals(listOf("note1.m4a"), h.deleted)
        assertTrue(h.noText.isEmpty())
    }

    @Test
    fun connectedWithoutLiveTranscribesTheFile() = runTest {
        val h = Harness(this, live = false, typed = "Typed")
        h.controller.start()
        h.controller.stop()
        advanceUntilIdle()
        assertEquals("Typed\nfrom file", h.field)
    }

    @Test
    fun aSendKeepsWhatIsShownAndIgnoresALateFinal() = runTest {
        val h = Harness(this, typed = "Typed")
        h.controller.start()
        runCurrent()
        h.channel.say("half", partial = "said")
        runCurrent()
        h.controller.stopKeepingShownText()
        assertEquals("Typed\nhalf said", h.field)
        assertFalse(h.controller.state.value.transcribing)
        assertFalse(h.controller.state.value.locked)

        h.field = ""
        h.channel.say("half said and more", final = true)
        advanceUntilIdle()
        assertEquals("", h.field, "the late final of a sent text never lands in the next one")
    }

    @Test
    fun discardPutsBackTheTypedText() = runTest {
        val h = Harness(this, keepAudio = true, typed = "Typed")
        h.controller.start()
        runCurrent()
        h.channel.say("noise")
        runCurrent()
        assertEquals("Typed\nnoise", h.field)
        h.controller.discard()
        advanceUntilIdle()
        assertEquals("Typed", h.field)
        assertEquals(1, h.recorder.cancelled)
        assertFalse(h.controller.state.value.recording)
    }

    @Test
    fun aRecorderThatCannotStartDropsTheLiveSession() = runTest {
        val h = Harness(this, recorder = FakeRecorder(startOk = false))
        assertFalse(h.controller.start())
        advanceUntilIdle()
        assertEquals(1, h.startFailures)
        assertFalse(h.controller.state.value.recording)
        assertEquals(listOf(SESSION), h.channel.stopped, "the daemon is told to end the session")
    }

    @Test
    fun anEmptyRecordingRestoresTheField() = runTest {
        val h = Harness(this, typed = "Typed", recorder = FakeRecorder(produces = false))
        h.controller.start()
        runCurrent()
        h.channel.say("ghost")
        runCurrent()
        h.controller.stop()
        advanceUntilIdle()
        assertEquals("Typed", h.field)
        assertFalse(h.controller.state.value.transcribing)
    }

    @Test
    fun theCapStopsAForgottenRecordingAndTheMeterTicks() = runTest {
        val h = Harness(this, live = false)
        h.controller.start()
        advanceTimeBy(1_150)
        val ticking = h.controller.state.value
        assertTrue(ticking.recording)
        assertEquals(1, ticking.seconds)
        assertEquals(0.5f, ticking.level)
        assertEquals(0.5f, ticking.levels.last())
        advanceTimeBy(1_000)
        assertFalse(h.controller.state.value.recording)
        advanceUntilIdle()
        assertEquals("from file", h.field)
    }

    @Test
    fun startingAnotherFieldsMicStopsTheFirst() = runTest {
        val first = Harness(this, live = false)
        val second = Harness(this, live = false)
        first.controller.start()
        second.controller.start()
        assertFalse(first.controller.state.value.recording)
        assertTrue(second.controller.state.value.recording)
        second.controller.stop()
        advanceUntilIdle()
        assertEquals("from file", first.field)
    }

    @Test
    fun joinKeepsTypedText() {
        assertEquals("said", joinTranscript("  ", "said", " "))
        assertEquals("typed said", joinTranscript("typed", "said", " "))
    }

    private companion object {
        const val SESSION = "s1"
    }
}
