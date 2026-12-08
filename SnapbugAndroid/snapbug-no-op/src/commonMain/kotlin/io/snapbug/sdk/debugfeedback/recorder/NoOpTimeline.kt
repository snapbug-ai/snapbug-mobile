package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** No-op двойник: ничего не регистрирует, модификатор возвращается как есть. */
@Composable
@Suppress("UNUSED_PARAMETER")
public fun Modifier.snapbugTap(id: String, role: String? = null): Modifier = this

/** No-op двойник: просто рисует содержимое. */
@Composable
public fun SnapbugTimelineRoot(content: @Composable () -> Unit) {
    content()
}
