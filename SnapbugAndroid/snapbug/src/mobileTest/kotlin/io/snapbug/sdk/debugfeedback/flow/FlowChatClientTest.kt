package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Телефон собирает чат и прогон из снимка и дельт демона; вся логика — на компьютере. */
class FlowChatClientTest {

    private val From = Protocol.FromDevice.DebugFeedback.Method
    private val To = Protocol.ToDevice.DebugFeedback.Method

    private class Harness(scope: TestScope) {
        val sent = mutableListOf<Pair<String, String>>()
        val events = MutableSharedFlow<FlowEvent>(extraBufferCapacity = 16)
        val client = FlowChatClient({ m, b -> sent += m to b }, events, scope.backgroundScope)
        fun lastRequestId(): String = Json.parseToJsonElement(sent.last().second).jsonObject["requestId"]!!.jsonPrimitive.content
        fun body(i: Int = sent.lastIndex) = Json.parseToJsonElement(sent[i].second).jsonObject
    }

    private fun TestScope.harness() = Harness(this).also { runCurrent() }

    private fun chatJson(vararg messages: String) =
        """{"id":"c1","title":"Чат","edits":false,"messages":[${messages.joinToString(",")}]}"""

    @Test
    fun firstMessageCreatesChatThenSends() = runTest {
        val h = harness()

        h.client.send("почему падает?", imageBase64 = "AAA")
        assertEquals(From.ChatOpen, h.sent.single().first)

        h.client.onEvent(FlowEvent(To.ChatSnapshot, """{"requestId":"${h.lastRequestId()}","chat":${chatJson()},"busy":false}"""))

        assertEquals(From.ChatSend, h.sent.last().first)
        val send = h.body()
        assertEquals("c1", send["chatId"]!!.jsonPrimitive.content)
        assertEquals("почему падает?", send["text"]!!.jsonPrimitive.content)
        assertEquals("AAA", send["imageBase64"]!!.jsonPrimitive.content)
    }

    @Test
    fun deltaReplacesMessageByIdAndAppendsNew() = runTest {
        val h = harness()
        h.client.openChat("c1")
        h.client.onEvent(
            FlowEvent(To.ChatSnapshot, """{"requestId":"${h.lastRequestId()}","busy":true,"chat":${chatJson(
                """{"id":"u1","role":"user","text":"вопрос"}""",
                """{"id":"a1","role":"assistant","text":"на","pending":true}""",
            )}}"""),
        )

        h.client.onEvent(FlowEvent(To.ChatMessage, """{"chatId":"c1","busy":false,"message":{"id":"a1","role":"assistant","text":"начало ответа","parts":[{"kind":"question","questions":[{"question":"Какой экран?","options":[{"label":"Главный"}]}]}]}}"""))
        h.client.onEvent(FlowEvent(To.ChatMessage, """{"chatId":"other","busy":false,"message":{"id":"x","role":"user","text":"чужое"}}"""))

        val chat = h.client.chat.value!!
        assertEquals(listOf("u1", "a1"), chat.messages.map { it.id })
        assertEquals("начало ответа", chat.messages[1].text)
        val question = chat.messages[1].parts.single() as FlowPart.Question
        assertEquals(listOf("Главный"), question.questions.single().options)
        assertEquals(false, chat.busy)
    }

    @Test
    fun deviceResultsComeWithSnapshotAndSurviveUpdatesWithoutThem() = runTest {
        val h = harness()
        h.client.openRun("r1")
        h.client.onEvent(FlowEvent(To.RunSnapshot, """{"requestId":"${h.lastRequestId()}","taskId":"r1","run":{"flowStatus":"started","device":[{"kind":"repro","verdict":"reproduced","reason":"кнопка молчит","shots":["до"]}]}}"""))

        val repro = h.client.runs.value["r1"]!!.device.single()
        assertEquals("repro:0", repro.shotRef(0))
        assertEquals("кнопка молчит", repro.reason)

        h.client.onEvent(FlowEvent(To.RunUpdate, """{"taskId":"r1","flowStatus":"started"}"""))
        assertEquals(listOf("repro"), h.client.runs.value["r1"]!!.device.map { it.kind })

        h.client.onEvent(FlowEvent(To.RunUpdate, """{"taskId":"r1","flowStatus":"done","device":[{"kind":"repro","verdict":"reproduced","shots":["до"]},{"kind":"verify","verdict":"passed","shots":["после","список"]}]}"""))
        val verify = h.client.runs.value["r1"]!!.device.last()
        assertEquals(listOf("после", "список"), verify.shots)
    }

    @Test
    fun runUpdateTracksWaitingAndManager() = runTest {
        val h = harness()
        h.client.openRun("r1")
        h.client.onEvent(FlowEvent(To.RunSnapshot, """{"requestId":"${h.lastRequestId()}","taskId":"r1","run":{"flowStatus":"waiting","waiting":{"gate":"gate1","message":"Посмотрите план"},"manager":{"messages":[],"thinking":false}}}"""))

        assertEquals("gate1", h.client.runs.value["r1"]!!.waiting!!.gate)

        h.client.onEvent(FlowEvent(To.RunUpdate, """{"taskId":"r1","flowStatus":"started"}"""))
        h.client.onEvent(FlowEvent(To.ManagerUpdate, """{"taskId":"r1","thinking":true,"messages":[{"id":"m1","role":"manager","text":"могу передать заметку","action":{"kind":"note","text":"учти iOS"},"actionState":"proposed"}]}"""))

        val run = h.client.runs.value["r1"]!!
        assertEquals("started", run.flowStatus)
        assertNull(run.waiting)
        assertTrue(run.managerThinking)
        assertEquals("note", run.manager.single().action!!.kind)
    }

    @Test
    fun reconnectReopensChatAndRuns() = runTest {
        val h = harness()
        h.client.openChat("c1")
        h.client.onEvent(FlowEvent(To.ChatSnapshot, """{"requestId":"${h.lastRequestId()}","busy":false,"chat":${chatJson()}}"""))
        h.client.openRun("r1")
        h.client.onEvent(FlowEvent(To.RunSnapshot, """{"requestId":"${h.lastRequestId()}","taskId":"r1","run":{"flowStatus":"started"}}"""))
        h.sent.clear()

        h.events.tryEmit(FlowEvent(FlowEvent.CONNECTED, "{}"))
        runCurrent()

        assertEquals(setOf(From.ChatOpen, From.RunOpen), h.sent.map { it.first }.toSet())
    }

    @Test
    fun refusalIsReported() = runTest {
        val h = harness()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()

        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"q","ok":false,"error":"not-allowed"}"""))
        runCurrent()

        assertEquals(listOf("not-allowed"), errors)
    }
}
