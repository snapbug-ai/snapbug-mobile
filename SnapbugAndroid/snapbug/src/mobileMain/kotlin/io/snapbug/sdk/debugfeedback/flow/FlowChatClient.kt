package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.debugfeedback.flow.FlowParse.bool
import io.snapbug.sdk.debugfeedback.flow.FlowParse.objects
import io.snapbug.sdk.debugfeedback.flow.FlowParse.str
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import kotlinx.coroutines.CoroutineScope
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
import kotlin.random.Random

private val From = Protocol.FromDevice.DebugFeedback.Method
private val To = Protocol.ToDevice.DebugFeedback.Method

/**
 * Чат и прогоны Flow на телефоне: запросы демону через [transport] и состояние, собранное из
 * ответов и пуша ([events]). Вся логика — в движке на компьютере; здесь только снимок + дельты.
 *
 * Один экземпляр на экран: открытый чат — один, прогоны — те, что открыли через [openRun].
 * После переподключения ([FlowEvent.CONNECTED]) всё открытое запрашивается заново.
 */
class FlowChatClient(
    private val transport: (method: String, body: String) -> Unit,
    events: Flow<FlowEvent>,
    scope: CoroutineScope,
) {
    private val _chats = MutableStateFlow<List<FlowChatSummary>?>(null)
    private val _chat = MutableStateFlow<FlowChatState?>(null)
    private val _runs = MutableStateFlow<Map<String, FlowRunState>>(emptyMap())
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val chats: StateFlow<List<FlowChatSummary>?> = _chats.asStateFlow()
    val chat: StateFlow<FlowChatState?> = _chat.asStateFlow()
    val runs: StateFlow<Map<String, FlowRunState>> = _runs.asStateFlow()
    /** Отказы демона: `flow-down`, `not-found`, `not-allowed` или текст ошибки движка. */
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    /** Чат, который ждём из `chatOpen` (requestId → первое сообщение нового чата). */
    private var openRequest: String? = null
    private var firstMessage: Pair<String, String?>? = null

    init {
        scope.launch { events.collect { onEvent(it) } }
    }

    fun listChats() = request(From.ChatList)

    /** [chatId] = `null` — новый чат в проекте приложения (демон создаёт его только для чтения). */
    fun openChat(chatId: String?) {
        if (chatId == null) _chat.value = null
        openRequest = request(From.ChatOpen) { chatId?.let { put("chatId", it) } }
    }

    /** Сообщение в открытый чат; если чата ещё нет — сначала создаём его, потом шлём. */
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

    fun answer(taskId: String, answers: List<Pair<String, String>>) = request(From.RunAnswer) {
        put("taskId", taskId)
        put("answers", buildJsonArray {
            answers.forEach { (q, a) -> add(buildJsonObject { put("q", q); put("a", a) }) }
        })
    }

    /** [action]: `approve` / `reject` / `accept` / `fix` / `cancel` — как кнопки гейта во Flow. */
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

    private fun request(method: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): String {
        val requestId = "f" + Random.nextLong().toULong().toString(36)
        transport(method, buildJsonObject { put("requestId", requestId); body() }.toString())
        return requestId
    }

    internal fun onEvent(event: FlowEvent) {
        if (event.method == FlowEvent.CONNECTED) {
            _chat.value?.let { openChat(it.id) }
            _runs.value.keys.forEach(::openRun)
            return
        }
        val body = runCatching { Json.parseToJsonElement(event.body).jsonObject }.getOrNull() ?: return
        when (event.method) {
            To.FlowResult -> if (!body.bool("ok")) {
                if (body.str("requestId") == openRequest) {
                    openRequest = null
                    firstMessage = null
                }
                _errors.tryEmit(body.str("error") ?: "error")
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
}
