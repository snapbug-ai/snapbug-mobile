package io.snapbug.sdk.debugfeedback.flow

/**
 * Первое сообщение чата с телефона: кто спрашивает и с какого экрана — агенту это контекст,
 * а в истории Flow на компьютере видно, откуда пришёл вопрос. Дальше — просто текст.
 */
internal fun firstMessageText(question: String, persona: String, screen: String?): String {
    val who = listOfNotNull("с телефона", persona.uppercase(), screen?.takeIf { it.isNotBlank() }?.let { "экран: $it" })
    return "(${who.joinToString(" · ")})\n$question"
}

/** Что агент делает сейчас: последний вызов инструмента в недописанном ответе. */
internal fun FlowChatMessage.activity(): String? =
    if (!pending) null else parts.filterIsInstance<FlowPart.Tool>().lastOrNull()?.text

/** Варианты ответа на вопрос агента; пока ответ пишется — не предлагаем. */
internal fun FlowChatMessage.questionOptions(): List<String> =
    if (pending) emptyList() else parts.filterIsInstance<FlowPart.Question>().lastOrNull()?.questions?.firstOrNull()?.options.orEmpty()

/** Текст ответа с вопросом агента, если сам ответ — только вопрос (AskUserQuestion без текста). */
internal fun FlowChatMessage.displayText(): String {
    val question = parts.filterIsInstance<FlowPart.Question>().lastOrNull()?.questions?.firstOrNull()?.question
    return when {
        text.isNotBlank() && question != null && question !in text -> "$text\n\n$question"
        text.isNotBlank() -> text
        question != null -> question
        else -> error.orEmpty()
    }
}
