package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** No-op: registers nothing and returns the modifier as is. */
@Composable
@Suppress("UNUSED_PARAMETER")
public fun Modifier.snapbugTap(id: String, role: String? = null): Modifier = this

/** No-op: just draws the content. */
@Composable
public fun SnapbugTimelineRoot(content: @Composable () -> Unit) {
    content()
}
