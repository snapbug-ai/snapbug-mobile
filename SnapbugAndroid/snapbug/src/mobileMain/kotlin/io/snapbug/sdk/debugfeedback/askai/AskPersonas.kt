package io.snapbug.sdk.debugfeedback.askai

/**
 * Personas offered by the Ask AI screen: wire id → display label, in render order.
 * Both platforms iterate this, so a reorder cannot desync the label from the id it sends.
 * Labels are proper nouns and stay the same in every locale.
 */
internal val ASK_PERSONAS = listOf("qa" to "QA", "pm" to "PM", "owner" to "Owner")
