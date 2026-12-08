@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.video

import io.snapbug.sdk.debugfeedback.internal.logError
import io.snapbug.sdk.debugfeedback.internal.logWarning
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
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
import platform.Foundation.NSTimer
import platform.Foundation.NSURL
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.ReplayKit.RPSampleBufferTypeAudioMic
import platform.ReplayKit.RPSampleBufferTypeVideo
import platform.ReplayKit.RPScreenRecorder
import platform.UIKit.UIScreen
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Wraps [RPScreenRecorder] for in-app screen recording.
 *
 * Uses `startCaptureWithHandler` to receive sample buffers and writes them
 * to an MP4 file via [AVAssetWriter]. This approach works on both real
 * devices and the iOS Simulator (unlike `stopRecordingWithOutputURL`).
 *
 * The recording automatically stops after [maxDurationMs] (default 120 s).
 */
internal class ScreenRecorderIos(
    private val outputPath: String,
    private val maxDurationMs: Long = 120_000,
    private val onMaxDurationReached: () -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private var started = false
    private var maxDurationTimer: NSTimer? = null
    private var assetWriter: AVAssetWriter? = null
    private var videoInput: AVAssetWriterInput? = null
    private var audioInput: AVAssetWriterInput? = null
    private var sessionStarted = false

    val isRecording: Boolean get() = started

    /**
     * Starts screen recording using the capture API + AVAssetWriter.
     * [completion] receives `true` on success, `false` on failure.
     * Must be called on the main thread.
     */
    fun start(completion: (Boolean) -> Unit) {
        if (started) { completion(true); return }

        val recorder = RPScreenRecorder.sharedRecorder()
        logWarning(TAG, "start requested, outputPath=$outputPath, isAvailable=${recorder.isAvailable()}")
        if (!recorder.isAvailable()) {
            onError("Screen recording is not available on this device")
            completion(false)
            return
        }

        // Prepare AVAssetWriter
        val url = NSURL.fileURLWithPath(outputPath)
        NSFileManager.defaultManager.removeItemAtURL(url, error = null)

        val writer = try {
            AVAssetWriter(uRL = url, fileType = AVFileTypeMPEG4, error = null)
        } catch (e: Exception) {
            logError(TAG, "Failed to create AVAssetWriter: ${e.message}")
            onError("Failed to create video writer")
            completion(false)
            return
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
        val vInput = AVAssetWriterInput(
            mediaType = AVMediaTypeVideo,
            outputSettings = videoSettings,
        )
        vInput.expectsMediaDataInRealTime = true
        writer.addInput(vInput)

        // Narration is the point of recording a bug: the reporter talks through what is wrong
        // while it happens, and the inspector transcribes that track. ReplayKit hands mic
        // buffers over only when the mic is enabled *before* capture starts, and they need
        // their own AAC input on the writer.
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
        if (writer.canAddInput(aInput)) writer.addInput(aInput) else {
            logWarning(TAG, "Writer refused the audio input — recording without narration")
        }

        assetWriter = writer
        videoInput = vInput
        audioInput = aInput.takeIf { writer.inputs.contains(it) }
        sessionStarted = false

        // Requires NSMicrophoneUsageDescription in the host app's Info.plist; without it iOS
        // kills the process the moment ReplayKit opens the mic.
        recorder.setMicrophoneEnabled(true)
        recorder.startCaptureWithHandler(
            captureHandler = { sampleBuffer, bufferType, error ->
                if (error != null || sampleBuffer == null) return@startCaptureWithHandler
                when (bufferType) {
                    RPSampleBufferTypeVideo -> appendVideoSample(sampleBuffer)
                    RPSampleBufferTypeAudioMic -> appendAudioSample(sampleBuffer)
                    else -> Unit // app audio: not captured, it is the host app's own playback
                }
            },
            completionHandler = { error ->
                dispatch_async(dispatch_get_main_queue()) {
                    logWarning(TAG, "startCaptureWithHandler callback, error=${error?.localizedDescription}")
                    if (error != null) {
                        logError(TAG, "startCapture failed: ${error.localizedDescription}")
                        onError("Failed to start recording: ${error.localizedDescription}")
                        completion(false)
                    } else {
                        started = true
                        startMaxDurationTimer()
                        logWarning(TAG, "Screen recording started (capture mode)")
                        completion(true)
                    }
                }
            },
        )
    }

    private fun appendVideoSample(sampleBuffer: CMSampleBufferRef) {
        val writer = assetWriter ?: return
        val input = videoInput ?: return

        if (writer.status == AVAssetWriterStatusFailed) {
            logError(TAG, "Writer failed: ${writer.error?.localizedDescription}")
            return
        }

        if (!sessionStarted) {
            if (!writer.startWriting()) {
                logError(TAG, "startWriting failed: ${writer.error?.localizedDescription}")
                return
            }
            writer.startSessionAtSourceTime(CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
            sessionStarted = true
            logWarning(TAG, "AVAssetWriter session started")
        }

        if (writer.status == AVAssetWriterStatusWriting && input.isReadyForMoreMediaData()) {
            input.appendSampleBuffer(sampleBuffer)
        }
    }

    /**
     * Mic buffers usually arrive before the first video frame. The writer session is anchored
     * to video (see [appendVideoSample]), so anything earlier is dropped rather than used to
     * start the session — starting it on audio would offset every video frame after it.
     */
    private fun appendAudioSample(sampleBuffer: CMSampleBufferRef) {
        val writer = assetWriter ?: return
        val input = audioInput ?: return
        if (!sessionStarted || writer.status != AVAssetWriterStatusWriting) return
        if (input.isReadyForMoreMediaData()) {
            input.appendSampleBuffer(sampleBuffer)
        }
    }

    /**
     * Stops recording and finalises the MP4 file at [outputPath].
     * [completion] receives `true` if the file was saved successfully.
     * Must be called on the main thread.
     */
    fun stop(completion: (Boolean) -> Unit) {
        if (!started) { completion(false); return }
        started = false
        cancelTimer()

        logWarning(TAG, "stop requested, outputPath=$outputPath")

        RPScreenRecorder.sharedRecorder().stopCaptureWithHandler { error ->
            dispatch_async(dispatch_get_main_queue()) {
                logWarning(TAG, "stopCapture callback, error=${error?.localizedDescription}")
                if (error != null) {
                    logError(TAG, "stopCapture failed: ${error.localizedDescription}")
                    completion(false)
                    return@dispatch_async
                }

                val writer = assetWriter
                if (writer != null && writer.status == AVAssetWriterStatusWriting) {
                    videoInput?.markAsFinished()
                    audioInput?.markAsFinished()
                    writer.finishWritingWithCompletionHandler {
                        dispatch_async(dispatch_get_main_queue()) {
                            val success = writer.status == AVAssetWriterStatusCompleted
                            val exists = NSFileManager.defaultManager.fileExistsAtPath(outputPath)
                            logWarning(TAG, "finishWriting status=${writer.status}, fileExists=$exists")
                            if (success) {
                                logWarning(TAG, "Recording saved to $outputPath")
                            } else {
                                logError(TAG, "finishWriting failed: ${writer.error?.localizedDescription}")
                            }
                            completion(success)
                        }
                    }
                } else {
                    logWarning(TAG, "Writer not in writing state: status=${writer?.status}")
                    completion(false)
                }
            }
        }
    }

    /** Force-stops and discards the recording. */
    fun release() {
        if (started) {
            started = false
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
            maxDurationMs / 1000.0,
            repeats = false,
        ) { _ ->
            logWarning(TAG, "Max duration reached")
            onMaxDurationReached()
        }
    }

    private fun cancelTimer() {
        maxDurationTimer?.invalidate()
        maxDurationTimer = null
    }

    companion object {
        private const val TAG = "SnapbugScreenRecorder"
    }
}
