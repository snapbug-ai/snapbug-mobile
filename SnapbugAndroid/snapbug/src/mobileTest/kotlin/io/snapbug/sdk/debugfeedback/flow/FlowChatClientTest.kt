package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun startFixSendsAutopilotAndNewReportIsStartable() = runTest {
        val h = harness()
        h.client.openRun("r1")
        h.client.onEvent(FlowEvent(To.RunSnapshot, """{"requestId":"${h.lastRequestId()}","taskId":"r1","run":{"flowStatus":"new"}}"""))
        assertEquals(true, h.client.runs.value["r1"]!!.canStartFix)

        h.client.startFix("r1", autopilot = true)
        assertEquals(From.RunStart, h.sent.last().first)
        assertEquals("r1", h.body()["taskId"]!!.jsonPrimitive.content)
        assertEquals("true", h.body()["autopilot"]!!.jsonPrimitive.content)

        h.client.onEvent(FlowEvent(To.RunSnapshot, """{"taskId":"r1","run":{"flowStatus":"started"}}"""))
        assertEquals(false, h.client.runs.value["r1"]!!.canStartFix)

        h.client.dismiss("r1")
        assertEquals(From.RunDismiss, h.sent.last().first)
    }

    @Test
    fun projectListIsRequestedAndParsedToIdAndName() = runTest {
        val h = harness()
        assertNull(h.client.projects.value)
        h.client.listProjects()
        assertEquals(From.ProjectList, h.sent.last().first)
        h.client.onEvent(FlowEvent(To.ProjectListResponse, """{"requestId":"${h.lastRequestId()}","projects":[{"id":"p1","name":"Alpha"},{"id":"p2","name":"Beta"},{"name":"no id"}]}"""))
        assertEquals(listOf(ProjectRef("p1", "Alpha"), ProjectRef("p2", "Beta")), h.client.projects.value)
    }

    @Test
    fun setProjectReportsSuccessAndRefusalPerRequest() = runTest {
        val h = harness()
        val moves = mutableListOf<ProjectMoveResult>()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.projectMoves.collect { moves += it } }
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()

        h.client.setProject("t1", "p2")
        assertEquals(From.IssueSetProject, h.sent.last().first)
        assertEquals("t1", h.body()["taskId"]!!.jsonPrimitive.content)
        assertEquals("p2", h.body()["projectId"]!!.jsonPrimitive.content)
        val first = h.lastRequestId()
        h.client.setProject("t2", "p1")
        val second = h.lastRequestId()

        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$first","ok":true}"""))
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$second","ok":false,"error":"not-allowed"}"""))
        runCurrent()

        assertEquals(
            listOf(ProjectMoveResult("t1", "p2", true), ProjectMoveResult("t2", "p1", false, "not-allowed")),
            moves,
        )
        // A refused move is reported on projectMoves only.
        assertTrue(errors.isEmpty())
    }

    @Test
    fun aMoveReplyDuringSendIsMatched_andReconnectDoesNotFailAQueuedMove() = runTest {
        val events = MutableSharedFlow<FlowEvent>(extraBufferCapacity = 16)
        lateinit var client: FlowChatClient
        // The transport answers synchronously, before setProject returns.
        client = FlowChatClient({ m, b ->
            if (m == From.IssueSetProject && "\"t1\"" in b) {
                val id = Json.parseToJsonElement(b).jsonObject["requestId"]!!.jsonPrimitive.content
                client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$id","ok":true}"""))
            }
        }, events, backgroundScope)
        val moves = mutableListOf<ProjectMoveResult>()
        backgroundScope.launch { client.projectMoves.collect { moves += it } }
        runCurrent()

        client.setProject("t1", "p1")
        val queued = client.setProject("t2", "p2")
        // The SDK reports `connected` before it flushes its offline queue: the move is still on its way.
        client.onEvent(FlowEvent(FlowEvent.CONNECTED, "{}"))
        runCurrent()
        client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$queued","ok":true}"""))
        runCurrent()

        assertEquals(
            listOf(ProjectMoveResult("t1", "p1", true), ProjectMoveResult("t2", "p2", true)),
            moves,
            "the instant reply matched its move; the queued one was applied after the reconnect",
        )
    }

    @Test
    fun anUnansweredMoveFailsAfterTheTimeout_andALateOkStillRefreshes() = runTest {
        val h = harness()
        val moves = mutableListOf<ProjectMoveResult>()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.projectMoves.collect { moves += it } }
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()

        val late = h.client.setProject("t1", "p1")
        val refused = h.client.setProject("t2", "p2")
        advanceTimeBy(FlowChatClient.MOVE_TIMEOUT_MS - 1)
        runCurrent()
        assertTrue(moves.isEmpty(), "still waiting")
        advanceTimeBy(2)
        runCurrent()
        assertEquals(
            listOf(ProjectMoveResult("t1", "p1", false, "flow-down"), ProjectMoveResult("t2", "p2", false, "flow-down")),
            moves,
        )

        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$late","ok":true}"""))
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$refused","ok":false,"error":"not-allowed"}"""))
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$late","ok":true}"""))
        runCurrent()

        assertEquals(ProjectMoveResult("t1", "p1", true), moves.drop(2).single(), "a late success is emitted once; a late refusal is not")
        assertTrue(errors.isEmpty(), "late move replies are never run errors")
    }

    @Test
    fun unansweredProjectListRequestsAreBounded() = runTest {
        val h = harness()
        repeat(FlowChatClient.MAX_PENDING_LISTS + 5) { h.client.listProjects() }
        assertEquals(FlowChatClient.MAX_PENDING_LISTS, h.client.pendingListCount)
        h.client.onEvent(FlowEvent(To.ProjectListResponse, """{"requestId":"${h.lastRequestId()}","projects":[]}"""))
        assertEquals(FlowChatClient.MAX_PENDING_LISTS - 1, h.client.pendingListCount)
    }

    @Test
    fun verifyAvailabilityIsRequestedAndParsed() = runTest {
        val h = harness()
        assertNull(h.client.verifyAvailability.value)
        h.client.checkVerify("com.app", "android")
        assertEquals(From.VerifyAvailability, h.sent.last().first)
        assertEquals("com.app", h.body()["appId"]!!.jsonPrimitive.content)
        assertEquals("android", h.body()["platform"]!!.jsonPrimitive.content)
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"${h.lastRequestId()}","available":false,"reason":"no_device"}"""))
        assertEquals(VerifyAvailability(false, "no_device"), h.client.verifyAvailability.value)
    }

    @Test
    fun aRefusedVerifyRequestIsNotARunErrorAndKeepsTheDefault() = runTest {
        val h = harness()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()
        h.client.checkVerify("com.app", "ios")
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"${h.lastRequestId()}","ok":false,"error":"flow-down"}"""))
        runCurrent()
        assertTrue(errors.isEmpty())
        assertNull(h.client.verifyAvailability.value)
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"${h.lastRequestId()}","available":false,"reason":"no_device"}"""))
        assertNull(h.client.verifyAvailability.value)
    }

    @Test
    fun aNewVerifyCheckClearsTheOldAnswerAndIgnoresAStaleReply() = runTest {
        val h = harness()
        h.client.checkVerify("com.a", "android")
        val first = h.lastRequestId()
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"$first","available":false,"reason":"no_device"}"""))
        h.client.checkVerify("com.b", "android")
        assertNull(h.client.verifyAvailability.value)
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"$first","available":false,"reason":"no_device"}"""))
        assertNull(h.client.verifyAvailability.value)
    }

    @Test
    fun anUnansweredVerifyCheckCannotOverwriteANewerOne() = runTest {
        val h = harness()
        h.client.checkVerify("com.a", "android")
        val first = h.lastRequestId()
        h.client.checkVerify("com.b", "android")
        val second = h.lastRequestId()
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"$first","available":false,"reason":"no_device"}"""))
        assertNull(h.client.verifyAvailability.value)
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"$second","available":true}"""))
        assertEquals(VerifyAvailability(true, null), h.client.verifyAvailability.value)
    }

    @Test
    fun aRefusalForASupersededVerifyCheckIsNotARunError() = runTest {
        val h = harness()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()
        h.client.checkVerify("com.a", "android")
        val first = h.lastRequestId()
        h.client.checkVerify("com.b", "android")
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"$first","ok":false,"error":"flow-down"}"""))
        h.client.onEvent(FlowEvent(To.VerifyAvailabilityResponse, """{"requestId":"$first","available":false,"reason":"no_device"}"""))
        runCurrent()
        assertTrue(errors.isEmpty())
        assertNull(h.client.verifyAvailability.value)
    }

    @Test
    fun aRefusedProjectListIsNotARunError() = runTest {
        val h = harness()
        val errors = mutableListOf<String>()
        backgroundScope.launch { h.client.errors.collect { errors += it } }
        runCurrent()

        h.client.listProjects()
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"${h.lastRequestId()}","ok":false,"error":"flow-down"}"""))
        h.client.openRun("t1")
        h.client.onEvent(FlowEvent(To.FlowResult, """{"requestId":"${h.lastRequestId()}","ok":false,"error":"not-found"}"""))
        runCurrent()

        assertNull(h.client.projects.value)
        assertEquals(listOf("not-found"), errors, "only the run refusal is an error")
    }
}
