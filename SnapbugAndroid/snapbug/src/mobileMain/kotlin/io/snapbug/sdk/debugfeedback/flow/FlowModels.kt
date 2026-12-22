package io.snapbug.sdk.debugfeedback.flow

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// Flow chat and run models on the phone: a subset of what the engine sends. Fields the phone
// doesn't show aren't read.

/** A desktop project a report can be filed under; the desktop sends only these two fields. */
@kotlinx.serialization.Serializable
data class ProjectRef(val id: String, val name: String) {
    /** What a picker shows: [name], or [id] when the project has no name. */
    val label: String get() = name.ifBlank { id }
}

/** The desktop's answer to "can this report be verified on a device"; [reason] is a desktop reason code. */
data class VerifyAvailability(val available: Boolean, val reason: String?)

/** Outcome of one [FlowChatClient.setProject] request; [error] is the refusal text when [ok] is false. */
data class ProjectMoveResult(val taskId: String, val projectId: String, val ok: Boolean, val error: String? = null)

data class FlowChatSummary(val id: String, val title: String, val updatedAt: String, val busy: Boolean)

data class FlowChatState(
    val id: String,
    val title: String,
    /** A chat with code edits (created on the computer): read-only from the phone. */
    val edits: Boolean,
    val messages: List<FlowChatMessage>,
    val busy: Boolean,
)

data class FlowChatMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val parts: List<FlowPart>,
    /** The reply is still being written. */
    val pending: Boolean,
    /** The human's message is queued: the agent is busy with the previous one. */
    val queued: Boolean,
    val error: String?,
    val stopped: Boolean,
)

sealed interface FlowPart {
    data class Text(val text: String) : FlowPart
    data class Thinking(val text: String) : FlowPart
    /** A tool call as one line: "Read src/App.kt". */
    data class Tool(val text: String, val status: String?) : FlowPart
    data class Todos(val items: List<String>) : FlowPart
    data class Notice(val level: String, val text: String) : FlowPart
    /** The agent's question to the human: the answer goes as a regular message. */
    data class Question(val questions: List<FlowQuestion>) : FlowPart
}

data class FlowQuestion(val question: String, val header: String?, val options: List<String>, val multiSelect: Boolean)

/** What the run expects from a human: `gate0` answers, `gate1` plan, `gate2` acceptance, `limit` attempts exhausted. */
data class FlowWaiting(val gate: String, val message: String?, val questions: List<FlowClarifyQuestion>)

data class FlowClarifyQuestion(val q: String, val options: List<String>)

data class FlowManagerMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    /** Proposed action: note/pause/redo/back to plan/command. */
    val action: FlowManagerAction?,
    /** `proposed` (awaiting decision), `applied`, `dismissed`. */
    val actionState: String?,
    val error: Boolean,
)

data class FlowManagerAction(val kind: String, val text: String?, val command: String?)

data class FlowRunState(
    /** Inbox stage + `waiting`: `new|started|waiting|failed|done|cancelled|dismissed`. */
    val flowStatus: String?,
    val waiting: FlowWaiting?,
    val manager: List<FlowManagerMessage>,
    val managerThinking: Boolean,
    /** On-device stage results: bug reproduction, then fix verification. */
    val device: List<FlowDeviceResult> = emptyList(),
) {
    /** Inbox statuses where the desktop offers «Починить»; the phone offers the same choice. */
    val canStartFix: Boolean get() = flowStatus == "new" || flowStatus == "cancelled"
}

/**
 * On-device stage: [kind] is `repro` (bug before the fix) or `verify` (build with the fix). [verdict] is
 * `reproduced|not_reproduced|passed|blocking|unverified|skipped`. [shots] are screenshot captions; the
 * image is served by [shotRef].
 */
data class FlowDeviceResult(val kind: String, val verdict: String, val reason: String?, val shots: List<String>) {
    fun shotRef(index: Int) = "$kind:$index"
}

internal object FlowParse {

    fun project(o: JsonObject): ProjectRef? {
        val id = o.str("id") ?: return null
        return ProjectRef(id, o.str("name").orEmpty())
    }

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

    /** `null` means no field (an update without stage results); an empty list means there were no stages. */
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
