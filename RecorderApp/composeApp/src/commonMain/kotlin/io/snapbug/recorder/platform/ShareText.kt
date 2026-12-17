package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable

/** Opens the system share sheet with plain [text] (mail, messengers, AirDrop). */
@Composable
expect fun rememberShareText(): (text: String) -> Unit
