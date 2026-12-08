package io.snapbug.recorder.platform

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.snapbug.sdk.debugfeedback.qr.ConnectionInfo
import io.snapbug.sdk.debugfeedback.qr.parseConnectionUrl

@Composable
actual fun rememberQrScanner(onScanned: (ConnectionInfo) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val url = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_URL) ?: return@rememberLauncherForActivityResult
            val info = parseConnectionUrl(url) ?: return@rememberLauncherForActivityResult
            onScanned(info)
        }
    }
    return {
        launcher.launch(Intent(context, QrScannerActivity::class.java))
    }
}
