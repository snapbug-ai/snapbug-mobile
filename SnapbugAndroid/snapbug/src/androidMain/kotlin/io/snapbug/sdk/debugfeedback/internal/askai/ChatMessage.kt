package io.snapbug.sdk.debugfeedback.internal.askai

internal data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isLoading: Boolean = false,
    /** What the agent is doing right now while writing the reply: "Read src/App.kt". */
    val activity: String? = null,
    /** Answer options for the agent's question — a tap sends the option as a message. */
    val options: List<String> = emptyList(),
    val isError: Boolean = false,
)

internal enum class Role { USER, ASSISTANT }
