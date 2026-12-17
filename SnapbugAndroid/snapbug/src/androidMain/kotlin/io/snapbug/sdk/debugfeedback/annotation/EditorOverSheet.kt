package io.snapbug.sdk.debugfeedback.annotation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/**
 * The markup editor opened over the report sheet (SNA-268): system Back cancels the edit
 * ([onCancelEdit]), but only when there is nothing to close inside the editor.
 *
 * The order here is the whole point: of the enabled BackHandlers, the one registered last wins.
 * Ours comes before [editor], so `BackHandler(enabled = reportDataSheetOpen)` in
 * [AnnotationScreen] overrides it, and Back with the "Report data" sheet open closes the
 * sheet instead of discarding the marks. Declared after the editor, it always intercepted Back.
 */
@Composable
internal fun EditorOverSheet(onCancelEdit: () -> Unit, editor: @Composable () -> Unit) {
    BackHandler(onBack = onCancelEdit)
    editor()
}
