package io.snapbug.recorder.platform

import androidx.compose.runtime.Composable
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo

/**
 * Platform-specific QR code scanner for connecting to Snapbug Desktop.
 * Returns a launcher function that opens the camera and scans for
 * `snapbug://connect?host=...` QR codes.
 */
@Composable
expect fun rememberQrScanner(onScanned: (ConnectionInfo) -> Unit): () -> Unit
