package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.debugfeedback.flow.FlowParse.bool
import io.snapbug.sdk.debugfeedback.flow.FlowParse.objects
import io.snapbug.sdk.debugfeedback.flow.FlowParse.str
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.random.Random

private val From = Protocol.FromDevice.DebugFeedback.Method
private val To = Protocol.ToDevice.DebugFeedback.Method

/**
 * Flow chat and runs on the phone: requests to the desktop via [transport] and state assembled from
 * replies and pushes ([events]). All logic runs on the computer; this is only snapshot + deltas.
 *
 * One instance per screen: a single open chat, and the runs opened via [openRun]. After a
 * reconnect ([FlowEvent.CONNECTED]) everything open is requested again.
 *
 * [moveTimeoutMs]: how long a [setProject] waits for the desktop before it fails with `flow-down`.
 */
class FlowChatClient(
    private val transport: (method: String, body: String) -> Unit,
    events: Flow<FlowEvent>,
    private val scope: CoroutineScope,
    private val moveTimeoutMs: Long = MOVE_TIMEOUT_MS,
) {
    private val _chats = MutableStateFlow<List<FlowChatSummary>?>(null)
    private val _chat = MutableStateFlow<FlowChatState?>(null)
    private val _runs = MutableStateFlow<Map<String, FlowRunState>>(emptyMap())
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val _projects = MutableStateFlow<List<ProjectRef>?>(null)
    private val _verify = MutableStateFlow<VerifyAvailability?>(null)
    private val _projectMoves = MutableSharedFlow<ProjectMoveResult>(extraBufferCapacity = 8)

    val chats: StateFlow<List<FlowChatSummary>?> = _chats.asStateFlow()
    val chat: StateFlow<FlowChatState?> = _chat.asStateFlow()
    val runs: StateFlow<Map<String, FlowRunState>> = _runs.asStateFlow()
    /** Desktop projects (id + name only) from the last [listProjects]; `null` until the first reply. */
    val projects: StateFlow<List<ProjectRef>?> = _projects.asStateFlow()
    /**
     * The desktop's answer to the last [checkVerify]. `null` until a reply arrives, and again after
     * each new [checkVerify]; callers treat `null` (no connection, old desktop, slow reply) as
     * "available" so the report sheet never waits on it.
     */
    val verifyAvailability: StateFlow<VerifyAvailability?> = _verify.asStateFlow()
    /**
     * Outcome of every [setProject] request, success or refusal. A refused move is reported here
     * only, not on [errors], so a screen can revert exactly the change it made.
     */
    val projectMoves: SharedFlow<ProjectMoveResult> = _projectMoves.asSharedFlow()
    /** Refusals: `flow-down`, `not-found`, `not-allowed`, or the engine's error text. */
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    /** The chat awaited from `chatOpen` (requestId → first message of a new chat). */
    private var openRequest: String? = null
    private var firstMessage: Pair<String, String?>? = null

    /**
     * `issueSetProject` requests in flight: requestId → (taskId, projectId); moves that timed out
     * (a late `ok` still means the desktop applied them); and the last [MAX_PENDING_LISTS]
     * `projectList` requests in flight (their refusal is not a run error). Screens call in on the
     * main thread while replies arrive on the transport's, so all are guarded by [lock].
     */
    private val lock = SynchronizedObject()
    private val pendingMoves = mutableMapOf<String, Pair<String, String>>()
    private val expiredMoves = LinkedHashMap<String, Pair<String, String>>()
    private val pendingLists = LinkedHashSet<String>()
    private val pendingVerify = LinkedHashSet<String>()
    /** The newest [checkVerify] request: only its reply is applied; older ones are still swallowed. */
    private var latestVerify: String? = null

    internal val pendingListCount: Int get() = synchronized(lock) { pendingLists.size }

    init {
        scope.launch { events.collect { onEvent(it) } }
    }

    fun listChats() = request(From.ChatList)

    /**
     * Asks the desktop for the project list; the answer lands in [projects]. A refusal leaves
     * [projects] as it was and is not reported on [errors]: it is not about a run.
     */
    fun listProjects(): String =
        request(From.ProjectList, register = { id -> synchronized(lock) { pendingLists.addBounded(id, MAX_PENDING_LISTS) } })

    /** Asks the desktop whether a run for [appId] can be verified on a device; the answer lands in [verifyAvailability]. */
    fun checkVerify(appId: String, platform: String): String {
        _verify.value = null
        return request(From.VerifyAvailability, register = { id -> synchronized(lock) { pendingVerify.addBounded(id, MAX_PENDING_LISTS); latestVerify = id } }) {
            put("appId", appId)
            put("platform", platform)
        }
    }

    /**
     * Moves the report to another project on the desktop. The desktop refuses (`not-found`,
     * `not-allowed`, `flow-down`) once a run has started; the outcome is emitted on [projectMoves],
     * and on success the desktop pushes a fresh task list. Returns the request id.
     *
     * A request sent while offline waits in the SDK's queue and may still reach the desktop after a
     * reconnect, so it is not failed on reconnect: it fails with `flow-down` after [moveTimeoutMs]
     * without an answer, and a later `ok` is still emitted as a success so the screen refreshes.
     */
    fun setProject(taskId: String, projectId: String): String =
        // Registered before sending: a reply may arrive before the transport call returns.
        request(From.IssueSetProject, register = { id ->
            synchronized(lock) { pendingMoves[id] = taskId to projectId }
            scope.launch {
                delay(moveTimeoutMs)
                expireMove(id)
            }
        }) {
            put("taskId", taskId)
            put("projectId", projectId)
        }

    /** [chatId] = `null` starts a new chat in the app's project (the desktop creates it read-only). */
    fun openChat(chatId: String?) {
        if (chatId == null) _chat.value = null
        openRequest = request(From.ChatOpen) { chatId?.let { put("chatId", it) } }
    }

    /** Sends to the open chat; if there's no chat yet, creates it first, then sends. */
    fun send(text: String, imageBase64: String? = null) {
        val chat = _chat.value
        if (chat == null) {
            firstMessage = text to imageBase64
            if (openRequest == null) openChat(null)
            return
        }
        request(From.ChatSend) {
            put("chatId", chat.id)
            put("text", text)
            imageBase64?.let { put("imageBase64", it) }
        }
    }

    fun stop() {
        val chat = _chat.value ?: return
        request(From.ChatStop) { put("chatId", chat.id) }
    }

    fun openRun(taskId: String) = request(From.RunOpen) { put("taskId", taskId) }

    /** Start a fix run for the report, like «Починить» in the desktop inbox. */
    fun startFix(taskId: String, autopilot: Boolean) = request(From.RunStart) {
        put("taskId", taskId)
        put("autopilot", autopilot)
    }

    fun dismiss(taskId: String) = request(From.RunDismiss) { put("taskId", taskId) }

    fun answer(taskId: String, answers: List<Pair<String, String>>) = request(From.RunAnswer) {
        put("taskId", taskId)
        put("answers", buildJsonArray {
            answers.forEach { (q, a) -> add(buildJsonObject { put("q", q); put("a", a) }) }
        })
    }

    /** [action]: `approve` / `reject` / `accept` / `fix` / `cancel`, like the Flow gate buttons. */
    fun gate(taskId: String, action: String, comment: String? = null) = request(From.RunGate) {
        put("taskId", taskId)
        put("action", action)
        comment?.let { put("comment", it) }
    }

    fun askManager(taskId: String, text: String) = request(From.ManagerSend) {
        put("taskId", taskId)
        put("text", text)
    }

    fun resolveManager(taskId: String, msgId: String, apply: Boolean) = request(From.ManagerResolve) {
        put("taskId", taskId)
        put("msgId", msgId)
        put("apply", apply)
    }

    private fun request(
        method: String,
        register: (requestId: String) -> Unit = {},
        body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): String {
        val requestId = "f" + Random.nextLong().toULong().toString(36)
        register(requestId)
        transport(method, buildJsonObject { put("requestId", requestId); body() }.toString())
        return requestId
    }

    /** The desktop has not answered [requestId] in time: the screen reverts; a late `ok` still counts. */
    private fun expireMove(requestId: String) {
        val move = synchronized(lock) {
            pendingMoves.remove(requestId)?.also { expiredMoves.putBounded(requestId, it, MAX_EXPIRED_MOVES) }
        } ?: return
        _projectMoves.tryEmit(ProjectMoveResult(move.first, move.second, ok = false, error = FLOW_DOWN))
    }

    internal fun onEvent(event: FlowEvent) {
        if (event.method == FlowEvent.CONNECTED) {
            _chat.value?.let { openChat(it.id) }
            _runs.value.keys.forEach(::openRun)
            return
        }
        val body = runCatching { Json.parseToJsonElement(event.body).jsonObject }.getOrNull() ?: return
        when (event.method) {
            To.FlowResult -> {
                val requestId = body.str("requestId")
                val (move, expired, list) = synchronized(lock) {
                    Triple(
                        requestId?.let { pendingMoves.remove(it) },
                        requestId?.let { expiredMoves.remove(it) },
                        requestId != null && (pendingLists.remove(requestId) || pendingVerify.remove(requestId)),
                    )
                }
                if (list) return
                if (move != null) {
                    _projectMoves.tryEmit(
                        ProjectMoveResult(move.first, move.second, body.bool("ok"), body.str("error")),
                    )
                } else if (expired != null) {
                    // The screen already reverted on the timeout: only a late success matters.
                    if (body.bool("ok")) _projectMoves.tryEmit(ProjectMoveResult(expired.first, expired.second, ok = true))
                } else if (!body.bool("ok")) {
                    if (body.str("requestId") == openRequest) {
                        openRequest = null
                        firstMessage = null
                    }
                    _errors.tryEmit(body.str("error") ?: "error")
                }
            }
            To.ProjectListResponse -> {
                body.str("requestId")?.let { id -> synchronized(lock) { pendingLists.remove(id) } }
                _projects.value = body.objects("projects").mapNotNull(FlowParse::project)
            }
            To.VerifyAvailabilityResponse -> {
                val id = body.str("requestId") ?: return
                if (synchronized(lock) { pendingVerify.remove(id) && id == latestVerify }) {
                    _verify.value = VerifyAvailability(body.bool("available"), body.str("reason"))
                }
            }
            To.ChatListResponse -> _chats.value = body.objects("chats").mapNotNull(FlowParse::chatSummary)
            To.ChatSnapshot -> {
                if (body.str("requestId") != openRequest) return
                openRequest = null
                val chat = (body["chat"] as? JsonObject)?.let { FlowParse.chat(it, body.bool("busy")) } ?: return
                _chat.value = chat
                firstMessage?.let { (text, image) ->
                    firstMessage = null
                    send(text, image)
                }
            }
            To.ChatMessage -> {
                val message = (body["message"] as? JsonObject)?.let(FlowParse::message) ?: return
                _chat.update { chat ->
                    if (chat == null || chat.id != body.str("chatId")) return@update chat
                    val index = chat.messages.indexOfFirst { it.id == message.id }
                    val messages = if (index >= 0) chat.messages.toMutableList().also { it[index] = message } else chat.messages + message
                    chat.copy(messages = messages, busy = body.bool("busy"))
                }
            }
            To.RunSnapshot -> {
                val taskId = body.str("taskId") ?: return
                val run = (body["run"] as? JsonObject)?.let(FlowParse::run) ?: return
                _runs.update { it + (taskId to run) }
            }
            To.RunUpdate -> {
                val taskId = body.str("taskId") ?: return
                _runs.update { runs ->
                    val current = runs[taskId] ?: return@update runs
                    runs + (taskId to current.copy(
                        flowStatus = body.str("flowStatus") ?: current.flowStatus,
                        waiting = (body["waiting"] as? JsonObject)?.let(FlowParse::waiting),
                        device = FlowParse.device(body) ?: current.device,
                    ))
                }
            }
            To.ManagerUpdate -> {
                val taskId = body.str("taskId") ?: return
                val messages = (body["messages"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull(FlowParse::managerMessage)
                _runs.update { runs ->
                    val current = runs[taskId] ?: return@update runs
                    runs + (taskId to current.copy(manager = messages, managerThinking = body.bool("thinking")))
                }
            }
        }
    }

    private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

    private fun LinkedHashSet<String>.addBounded(id: String, max: Int) {
        add(id)
        while (size > max) remove(first())
    }

    private fun <V> LinkedHashMap<String, V>.putBounded(id: String, value: V, max: Int) {
        put(id, value)
        while (size > max) remove(keys.first())
    }

    internal companion object {
        /** Same code the desktop uses when Flow can't be reached. */
        const val FLOW_DOWN = "flow-down"
        const val MOVE_TIMEOUT_MS = 30_000L
        /** Unanswered list requests remembered; older ones are forgotten (a refusal then reads as an error). */
        const val MAX_PENDING_LISTS = 8
        const val MAX_EXPIRED_MOVES = 16
    }
}
