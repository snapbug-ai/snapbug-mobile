package io.snapbug.recorder.platform

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
actual val isDebugBuild: Boolean = Platform.isDebugBinary
