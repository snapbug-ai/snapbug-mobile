@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFoundation.AVAssetWriter
import platform.AVFoundation.AVAssetWriterInput
import platform.AVFoundation.AVAssetWriterStatusCompleted
import platform.AVFoundation.AVAssetWriterStatusFailed
import platform.AVFoundation.AVAssetWriterStatusWriting
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVVideoCodecKey
import platform.AVFoundation.AVVideoCodecTypeH264
import platform.AVFoundation.AVVideoHeightKey
import platform.AVFoundation.AVVideoWidthKey
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSTimer
import platform.Foundation.NSURL
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.ReplayKit.RPSampleBufferTypeAudioMic
import platform.ReplayKit.RPSampleBufferTypeVideo
import platform.ReplayKit.RPScreenRecorder
import platform.UIKit.UIScreen
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume

actual class ScreenRecorder {
    private val outputPath: String = "${NSTemporaryDirectory()}recorder_video.mp4"
    private val maxDurationMs: Long = 120_000

    private var started = false
    private var maxDurationTimer: NSTimer? = null
    private var assetWriter: AVAssetWriter? = null
    private var videoInput: AVAssetWriterInput? = null
    private var audioInput: AVAssetWriterInput? = null
    private var sessionStarted = false

    private val _isRecording = MutableStateFlow(false)
    actual val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    actual suspend fun start(): Boolean = suspendCancellableCoroutine { cont ->
        if (started) { cont.resume(true); return@suspendCancellableCoroutine }

        val recorder = RPScreenRecorder.sharedRecorder()
        if (!recorder.isAvailable()) { cont.resume(false); return@suspendCancellableCoroutine }

        val url = NSURL.fileURLWithPath(outputPath)
        NSFileManager.defaultManager.removeItemAtURL(url, error = null)

        val writer = try {
            AVAssetWriter(uRL = url, fileType = AVFileTypeMPEG4, error = null)
        } catch (_: Exception) {
            cont.resume(false); return@suspendCancellableCoroutine
        }

        val screenWidth: Int
        val screenHeight: Int
        UIScreen.mainScreen.nativeBounds.useContents {
            screenWidth = size.width.toInt()
            screenHeight = size.height.toInt()
        }

        val videoSettings = mapOf<Any?, Any?>(
            AVVideoCodecKey to AVVideoCodecTypeH264,
            AVVideoWidthKey to screenWidth,
            AVVideoHeightKey to screenHeight,
        )
        val vInput = AVAssetWriterInput(mediaType = AVMediaTypeVideo, outputSettings = videoSettings)
        vInput.expectsMediaDataInRealTime = true
        writer.addInput(vInput)

        // The reporter narrates the bug while recording it; without an audio input and an
        // enabled mic ReplayKit produces a mute file and there is nothing to transcribe.
        // Needs NSMicrophoneUsageDescription in the host Info.plist.
        val aInput = AVAssetWriterInput(
            mediaType = AVMediaTypeAudio,
            outputSettings = mapOf<Any?, Any?>(
                AVFormatIDKey to kAudioFormatMPEG4AAC,
                AVNumberOfChannelsKey to 1,
                AVSampleRateKey to 44100.0,
                AVEncoderBitRateKey to 128_000,
            ),
        )
        aInput.expectsMediaDataInRealTime = true
        if (writer.canAddInput(aInput)) writer.addInput(aInput)

        assetWriter = writer
        videoInput = vInput
        audioInput = aInput.takeIf { writer.inputs.contains(it) }
        sessionStarted = false

        recorder.setMicrophoneEnabled(true)
        recorder.startCaptureWithHandler(
            captureHandler = { sampleBuffer, bufferType, error ->
                if (error != null || sampleBuffer == null) return@startCaptureWithHandler
                when (bufferType) {
                    RPSampleBufferTypeVideo -> appendVideoSample(sampleBuffer)
                    RPSampleBufferTypeAudioMic -> appendAudioSample(sampleBuffer)
                    else -> Unit
                }
            },
            completionHandler = { error ->
                dispatch_async(dispatch_get_main_queue()) {
                    if (error != null) {
                        cont.resume(false)
                    } else {
                        started = true
                        _isRecording.value = true
                        startMaxDurationTimer()
                        cont.resume(true)
                    }
                }
            },
        )
    }

    private fun appendVideoSample(sampleBuffer: CMSampleBufferRef) {
        val writer = assetWriter ?: return
        val input = videoInput ?: return
        if (writer.status == AVAssetWriterStatusFailed) return

        if (!sessionStarted) {
            if (!writer.startWriting()) return
            writer.startSessionAtSourceTime(CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
            sessionStarted = true
        }

        if (writer.status == AVAssetWriterStatusWriting && input.isReadyForMoreMediaData()) {
            input.appendSampleBuffer(sampleBuffer)
        }
    }

    /** Mic buffers that arrive before the first video frame are dropped: the writer session
     *  is anchored to video, and starting it on audio would shift every frame after it. */
    private fun appendAudioSample(sampleBuffer: CMSampleBufferRef) {
        val writer = assetWriter ?: return
        val input = audioInput ?: return
        if (!sessionStarted || writer.status != AVAssetWriterStatusWriting) return
        if (input.isReadyForMoreMediaData()) {
            input.appendSampleBuffer(sampleBuffer)
        }
    }

    actual suspend fun stop(): String? = suspendCancellableCoroutine { cont ->
        if (!started) { cont.resume(null); return@suspendCancellableCoroutine }
        started = false
        _isRecording.value = false
        cancelTimer()

        RPScreenRecorder.sharedRecorder().stopCaptureWithHandler { error ->
            dispatch_async(dispatch_get_main_queue()) {
                if (error != null) { cont.resume(null); return@dispatch_async }

                val writer = assetWriter
                if (writer != null && writer.status == AVAssetWriterStatusWriting) {
                    videoInput?.markAsFinished()
                    audioInput?.markAsFinished()
                    writer.finishWritingWithCompletionHandler {
                        dispatch_async(dispatch_get_main_queue()) {
                            val success = writer.status == AVAssetWriterStatusCompleted
                            cont.resume(if (success) outputPath else null)
                        }
                    }
                } else {
                    cont.resume(null)
                }
            }
        }
    }

    actual fun release() {
        if (started) {
            started = false
            _isRecording.value = false
            cancelTimer()
            RPScreenRecorder.sharedRecorder().stopCaptureWithHandler { _ -> }
            assetWriter?.cancelWriting()
            assetWriter = null
            videoInput = null
            audioInput = null
        }
    }

    private fun startMaxDurationTimer() {
        cancelTimer()
        maxDurationTimer = NSTimer.scheduledTimerWithTimeInterval(
            maxDurationMs / 1000.0, repeats = false,
        ) { _ ->
            dispatch_async(dispatch_get_main_queue()) {
                if (started) release()
            }
        }
    }

    private fun cancelTimer() {
        maxDurationTimer?.invalidate()
        maxDurationTimer = null
    }
}
