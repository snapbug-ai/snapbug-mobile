package io.snapbug.sdk.debugfeedback.qr

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugApp
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.startSdkScreen
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import java.util.concurrent.Executors

/**
 * Full-screen camera activity that scans QR codes to establish a connection
 * with the Snapbug desktop app.
 *
 * On successful decode of an `snapbug://connect?host=...` URL, updates the
 * server host via [SnapbugApp.updateServerHost] and finishes.
 */
internal class QrScannerActivity : ComponentActivity(), SnapbugOwnUi {

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var qrProcessed = false
    private lateinit var previewView: PreviewView

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                Toast.makeText(this, Strings.cameraPermissionRequired, Toast.LENGTH_SHORT).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        previewView = PreviewView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        setContentView(previewView)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(cameraExecutor, ::analyzeImage) }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
                Toast.makeText(this, Strings.cameraFailed, Toast.LENGTH_SHORT).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @androidx.camera.core.ExperimentalGetImage
    private fun analyzeImage(imageProxy: ImageProxy) {
        if (qrProcessed) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees,
        )

        val scanner = BarcodeScanning.getClient()
        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                for (barcode in barcodes) {
                    if (barcode.valueType == Barcode.TYPE_URL || barcode.valueType == Barcode.TYPE_TEXT) {
                        val rawValue = barcode.rawValue ?: continue
                        val info = parseConnectionUrl(rawValue)
                        if (info != null) {
                            qrProcessed = true
                            onQrCodeScanned(info)
                            break
                        }
                    }
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Barcode scanning failed", e)
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun onQrCodeScanned(info: ConnectionInfo) {
        runOnUiThread {
            try {
                val snapbug = Snapbug.instance
                val relayHost = info.relayHost ?: info.environment?.relayHost
                Log.d(
                    TAG,
                    "QR scanned env=${info.environment} host=${info.host} relayHost=$relayHost roomCode=${info.roomCode} snapbugPresent=${snapbug != null}",
                )
                if (snapbug != null) {
                    if (relayHost != null && info.roomCode != null) {
                        snapbug.updateRelay(
                            relayHost = relayHost,
                            roomCode = info.roomCode,
                            serverHost = info.host,
                        )
                        Toast.makeText(this, Strings.connectingViaRelay(relayHost), Toast.LENGTH_SHORT).show()
                    } else if (info.host != null) {
                        snapbug.updateServerHost(info.host)
                        Toast.makeText(
                            this,
                            Strings.connectingToHost(info.host, info.wsPort),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } else if (info.host != null) {
                    SnapbugApp.instance?.updateServerHost(info.host)
                    Toast.makeText(
                        this,
                        Strings.connectingToHost(info.host, info.wsPort),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update connection", e)
            }

            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "QrScannerActivity"

        fun launch(context: Context) {
            // From "Connect" in the sheet: into the same task as the sheet (see startSdkScreen).
            context.startSdkScreen(Intent(context, QrScannerActivity::class.java))
        }
    }
}
