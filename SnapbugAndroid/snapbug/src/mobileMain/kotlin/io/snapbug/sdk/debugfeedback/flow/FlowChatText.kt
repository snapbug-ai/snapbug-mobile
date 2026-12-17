package io.snapbug.sdk.debugfeedback.flow

/**
 * First message of a chat from the phone: who asks and from which screen. It's context for the
 * agent, and the history on the computer shows where the question came from. After that, plain text.
 */
internal fun firstMessageText(question: String, persona: String, screen: String?): String {
    val who = listOfNotNull("с телефона", persona.uppercase(), screen?.takeIf { it.isNotBlank() }?.let { "экран: $it" })
    return "(${who.joinToString(" · ")})\n$question"
}

/** What the agent is doing now: the last tool call in an unfinished reply. */
internal fun FlowChatMessage.activity(): String? =
    if (!pending) null else parts.filterIsInstance<FlowPart.Tool>().lastOrNull()?.text

/** Answer options for the agent's question; not offered while the reply is still being written. */
internal fun FlowChatMessage.questionOptions(): List<String> =
    if (pending) emptyList() else parts.filterIsInstance<FlowPart.Question>().lastOrNull()?.questions?.firstOrNull()?.options.orEmpty()

/** Reply text with the agent's question, when the reply is only a question (AskUserQuestion without text). */
internal fun FlowChatMessage.displayText(): String {
    val question = parts.filterIsInstance<FlowPart.Question>().lastOrNull()?.questions?.firstOrNull()?.question
    return when {
        text.isNotBlank() && question != null && question !in text -> "$text\n\n$question"
        text.isNotBlank() -> text
        question != null -> question
        else -> error.orEmpty()
    }
}
