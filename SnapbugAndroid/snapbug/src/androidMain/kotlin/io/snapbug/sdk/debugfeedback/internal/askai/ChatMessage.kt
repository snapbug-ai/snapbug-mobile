package io.snapbug.sdk.debugfeedback.internal.askai

internal data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isLoading: Boolean = false,
    /** Что агент делает прямо сейчас, пока пишет ответ: «Read src/App.kt». */
    val activity: String? = null,
    /** Варианты ответа на вопрос агента — тап отправляет вариант сообщением. */
    val options: List<String> = emptyList(),
    val isError: Boolean = false,
)

internal enum class Role { USER, ASSISTANT }
