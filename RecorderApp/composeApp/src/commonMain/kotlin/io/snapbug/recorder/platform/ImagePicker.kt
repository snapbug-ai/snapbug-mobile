package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Platform-specific image picker. Launches system gallery/photo picker.
 */
@Composable
expect fun rememberImagePicker(onImagePicked: (ImageBitmap, ByteArray) -> Unit): () -> Unit
