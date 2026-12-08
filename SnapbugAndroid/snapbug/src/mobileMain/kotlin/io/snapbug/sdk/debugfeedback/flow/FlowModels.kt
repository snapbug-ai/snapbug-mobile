package io.snapbug.sdk.debugfeedback.flow

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// Модели чата и прогона Flow на телефоне — подмножество того, что шлёт движок
// (`SnapbugDesktop/flow/core/src/model/chat.ts`, `run.ts`). Чего телефон не показывает — не читаем.

data class FlowChatSummary(val id: String, val title: String, val updatedAt: String, val busy: Boolean)

data class FlowChatState(
    val id: String,
    val title: String,
    /** Чат с правками кода (создан на компьютере) — с телефона только читать. */
    val edits: Boolean,
    val messages: List<FlowChatMessage>,
    val busy: Boolean,
)

data class FlowChatMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val parts: List<FlowPart>,
    /** Ответ ещё пишется. */
    val pending: Boolean,
    /** Сообщение человека ждёт своей очереди: агент занят прошлым. */
    val queued: Boolean,
    val error: String?,
    val stopped: Boolean,
)

sealed interface FlowPart {
    data class Text(val text: String) : FlowPart
    data class Thinking(val text: String) : FlowPart
    /** Вызов инструмента одной строкой: «Read src/App.kt». */
    data class Tool(val text: String, val status: String?) : FlowPart
    data class Todos(val items: List<String>) : FlowPart
    data class Notice(val level: String, val text: String) : FlowPart
    /** Вопрос агента человеку: ответ уходит обычным сообщением. */
    data class Question(val questions: List<FlowQuestion>) : FlowPart
}

data class FlowQuestion(val question: String, val header: String?, val options: List<String>, val multiSelect: Boolean)

/** Чего прогон ждёт от человека: `gate0` — ответы на вопросы, `gate1` — план, `gate2` — приёмка, `limit` — попытки кончились. */
data class FlowWaiting(val gate: String, val message: String?, val questions: List<FlowClarifyQuestion>)

data class FlowClarifyQuestion(val q: String, val options: List<String>)

data class FlowManagerMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    /** Предложенное действие: заметка/пауза/переделать/к плану/команда. */
    val action: FlowManagerAction?,
    /** `proposed` — ждёт решения, `applied`, `dismissed`. */
    val actionState: String?,
    val error: Boolean,
)

data class FlowManagerAction(val kind: String, val text: String?, val command: String?)

data class FlowRunState(
    /** Стадия inbox + `waiting`: `new|started|waiting|failed|done|cancelled|dismissed`. */
    val flowStatus: String?,
    val waiting: FlowWaiting?,
    val manager: List<FlowManagerMessage>,
    val managerThinking: Boolean,
    /** Итоги стадий на устройстве: воспроизведение бага, затем проверка фикса. */
    val device: List<FlowDeviceResult> = emptyList(),
)

/**
 * Стадия на устройстве: [kind] `repro` (баг до исправления) или `verify` (сборка с фиксом). [verdict] —
 * `reproduced|not_reproduced|passed|blocking|unverified|skipped`. [shots] — подписи скриншотов; картинку
 * отдаёт демон по [shotRef].
 */
data class FlowDeviceResult(val kind: String, val verdict: String, val reason: String?, val shots: List<String>) {
    fun shotRef(index: Int) = "$kind:$index"
}

internal object FlowParse {

    fun chatSummary(o: JsonObject): FlowChatSummary? {
        val id = o.str("id") ?: return null
        return FlowChatSummary(id, o.str("title").orEmpty(), o.str("updatedAt").orEmpty(), o.bool("busy"))
    }

    fun chat(o: JsonObject, busy: Boolean): FlowChatState? {
        val id = o.str("id") ?: return null
        return FlowChatState(
            id = id,
            title = o.str("title").orEmpty(),
            edits = o.bool("edits"),
            messages = o.objects("messages").mapNotNull(::message),
            busy = busy,
        )
    }

    fun message(o: JsonObject): FlowChatMessage? {
        val id = o.str("id") ?: return null
        return FlowChatMessage(
            id = id,
            fromUser = o.str("role") == "user",
            text = o.str("text").orEmpty(),
            parts = o.objects("parts").mapNotNull(::part),
            pending = o.bool("pending"),
            queued = o.bool("queued"),
            error = o.str("error"),
            stopped = o.bool("stopped"),
        )
    }

    private fun part(o: JsonObject): FlowPart? = when (o.str("kind")) {
        "text" -> FlowPart.Text(o.str("text").orEmpty())
        "thinking" -> FlowPart.Thinking(o.str("text").orEmpty())
        "tool" -> FlowPart.Tool(o.str("text").orEmpty(), o.str("status"))
        "todos" -> FlowPart.Todos(o.objects("items").mapNotNull { it.str("text") })
        "notice" -> FlowPart.Notice(o.str("level") ?: "info", o.str("text").orEmpty())
        "question" -> FlowPart.Question(
            o.objects("questions").mapNotNull { q ->
                val text = q.str("question") ?: return@mapNotNull null
                FlowQuestion(text, q.str("header"), q.objects("options").mapNotNull { it.str("label") }, q.bool("multiSelect"))
            },
        )
        else -> null
    }

    fun run(o: JsonObject): FlowRunState {
        val manager = o["manager"] as? JsonObject
        return FlowRunState(
            flowStatus = o.str("flowStatus"),
            waiting = (o["waiting"] as? JsonObject)?.let(::waiting),
            manager = manager?.objects("messages").orEmpty().mapNotNull(::managerMessage),
            managerThinking = manager?.bool("thinking") ?: false,
            device = device(o).orEmpty(),
        )
    }

    /** `null` — поля нет (обновление без итогов стадий), пустой список — стадий не было. */
    fun device(o: JsonObject): List<FlowDeviceResult>? = (o["device"] as? JsonArray)?.filterIsInstance<JsonObject>()?.mapNotNull { r ->
        val kind = r.str("kind") ?: return@mapNotNull null
        FlowDeviceResult(kind, r.str("verdict").orEmpty(), r.str("reason"), (r["shots"] as? JsonArray).strings())
    }

    fun waiting(o: JsonObject): FlowWaiting? {
        val gate = o.str("gate") ?: return null
        return FlowWaiting(
            gate = gate,
            message = o.str("message"),
            questions = o.objects("questions").mapNotNull { q ->
                q.str("q")?.let { FlowClarifyQuestion(it, (q["options"] as? JsonArray).strings()) }
            },
        )
    }

    fun managerMessage(o: JsonObject): FlowManagerMessage? {
        val id = o.str("id") ?: return null
        val action = (o["action"] as? JsonObject)?.let { a ->
            a.str("kind")?.let { FlowManagerAction(it, a.str("text"), a.str("command")) }
        }
        return FlowManagerMessage(id, o.str("role") == "user", o.str("text").orEmpty(), action, o.str("actionState"), o.bool("error"))
    }

    fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun JsonObject.bool(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull ?: false
    fun JsonObject.objects(name: String): List<JsonObject> = (this[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonArray?.strings(): List<String> =
        orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
