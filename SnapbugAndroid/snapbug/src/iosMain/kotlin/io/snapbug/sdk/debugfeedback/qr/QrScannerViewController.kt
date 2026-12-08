@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.qr

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetHigh
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UILabel
import platform.UIKit.UITextAlignmentCenter
import platform.UIKit.UIViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import kotlinx.cinterop.useContents
import io.snapbug.sdk.debugfeedback.internal.Strings

/**
 * QR code scanner view controller using AVCaptureSession.
 * Shows the camera preview full-screen with a Cancel button and scans for QR codes.
 */
internal class QrScannerViewController(
    private val onResult: (String) -> Unit,
    private val onDismiss: () -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    private var captureSession: AVCaptureSession? = null
    private var previewLayer: AVCaptureVideoPreviewLayer? = null
    private var hasDeliveredResult = false

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor

        addCancelButton()
        checkCameraAuthorization()
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.setFrame(view.bounds)
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        stopSession()
    }

    // -- Cancel button --

    private fun addCancelButton() {
        val btn = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        btn.setFrame(CGRectMake(16.0, 54.0, 80.0, 44.0))
        btn.setTitle(Strings.cancel, forState = UIControlStateNormal)
        btn.setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
        btn.titleLabel?.font = UIFont.systemFontOfSize(17.0)
        btn.addTarget(
            target = this,
            action = NSSelectorFromString("cancelTapped"),
            forControlEvents = UIControlEventTouchUpInside,
        )
        view.addSubview(btn)
        // Bring to front so it's above the preview layer
        view.bringSubviewToFront(btn)
    }

    @ObjCAction
    fun cancelTapped() {
        stopSession()
        onDismiss()
    }

    // -- Camera authorization --

    private fun checkCameraAuthorization() {
        // Touching the camera without NSCameraUsageDescription makes iOS SIGKILL the host app,
        // so bail out with a readable message instead of taking the app down.
        if (!hasCameraUsageDescription()) {
            showNoCameraMessage(Strings.cameraUsageDescriptionMissing)
            return
        }
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> {
                setupCaptureSession()
            }
            AVAuthorizationStatusNotDetermined -> {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) {
                        if (granted) {
                            setupCaptureSession()
                        } else {
                            showNoCameraMessage(Strings.cameraPermissionRequired)
                        }
                    }
                }
            }
            AVAuthorizationStatusDenied, AVAuthorizationStatusRestricted -> {
                showNoCameraMessage(Strings.cameraPermissionRequired)
            }
        }
    }

    private fun hasCameraUsageDescription(): Boolean {
        val value = NSBundle.mainBundle.objectForInfoDictionaryKey("NSCameraUsageDescription") as? String
        return !value.isNullOrBlank()
    }

    private fun showNoCameraMessage(text: String) {
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val label = UILabel().apply {
            setFrame(CGRectMake(20.0, vh / 2.0 - 40.0, vw - 40.0, 80.0))
            this.text = text
            textColor = UIColor.whiteColor
            textAlignment = UITextAlignmentCenter
            numberOfLines = 0
            font = UIFont.systemFontOfSize(16.0)
        }
        view.addSubview(label)
    }

    // -- Capture session --

    private fun setupCaptureSession() {
        val session = AVCaptureSession()
        session.sessionPreset = AVCaptureSessionPresetHigh

        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
        if (device == null) {
            showNoCameraMessage(Strings.cameraFailed)
            return
        }

        val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
        if (input == null || !session.canAddInput(input)) {
            showNoCameraMessage(Strings.cameraFailed)
            return
        }
        session.addInput(input)

        val metadataOutput = AVCaptureMetadataOutput()
        if (!session.canAddOutput(metadataOutput)) {
            showNoCameraMessage(Strings.cameraFailed)
            return
        }
        session.addOutput(metadataOutput)

        val delegate = MetadataDelegate { qrString ->
            if (!hasDeliveredResult) {
                hasDeliveredResult = true
                stopSession()
                onResult(qrString)
            }
        }
        // Keep strong reference to delegate to prevent GC
        this.metadataDelegate = delegate

        metadataOutput.setMetadataObjectsDelegate(delegate, queue = dispatch_get_main_queue())
        metadataOutput.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)

        // Preview layer
        val preview = AVCaptureVideoPreviewLayer(session = session)
        preview.videoGravity = AVLayerVideoGravityResizeAspectFill
        preview.setFrame(view.bounds)
        view.layer.insertSublayer(preview, atIndex = 0u)
        previewLayer = preview

        captureSession = session

        // Start session on background queue
        dispatch_async(dispatch_get_main_queue()) {
            session.startRunning()
        }

        // Re-bring cancel button to front
        for (subview in view.subviews) {
            if (subview is UIButton) {
                view.bringSubviewToFront(subview as UIButton)
            }
        }
    }

    private var metadataDelegate: MetadataDelegate? = null

    private fun stopSession() {
        val session = captureSession ?: return
        captureSession = null
        dispatch_async(dispatch_get_main_queue()) {
            if (session.isRunning()) {
                session.stopRunning()
            }
        }
    }
}

/**
 * Delegate that receives QR code metadata from AVCaptureMetadataOutput.
 */
private class MetadataDelegate(
    private val onQrDetected: (String) -> Unit,
) : platform.darwin.NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {

    override fun captureOutput(
        output: platform.AVFoundation.AVCaptureOutput,
        didOutputMetadataObjects: List<*>,
        fromConnection: platform.AVFoundation.AVCaptureConnection,
    ) {
        for (obj in didOutputMetadataObjects) {
            if (obj is AVMetadataMachineReadableCodeObject && obj.type == AVMetadataObjectTypeQRCode) {
                val value = obj.stringValue ?: continue
                onQrDetected(value)
                return
            }
        }
    }
}
