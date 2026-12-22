@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatInt16
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.setActive
import platform.AudioToolbox.ExtAudioFileCreateWithURL
import platform.AudioToolbox.ExtAudioFileDispose
import platform.AudioToolbox.ExtAudioFileRef
import platform.AudioToolbox.ExtAudioFileRefVar
import platform.AudioToolbox.ExtAudioFileSetProperty
import platform.AudioToolbox.ExtAudioFileWriteAsync
import platform.AudioToolbox.kAudioFileFlags_EraseFile
import platform.AudioToolbox.kAudioFileM4AType
import platform.AudioToolbox.kExtAudioFileProperty_ClientDataFormat
import platform.CoreAudioTypes.AudioStreamBasicDescription
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import kotlin.concurrent.Volatile
import kotlin.math.log10
import kotlin.math.sqrt

private const val STREAM_RATE = 16_000.0

/**
 * Voice-note recorder with one microphone tap ([AVAudioEngine]) feeding two sinks: the PCM16 LE
 * 16 kHz mono stream for live dictation (`onPcm`, called on the audio thread) and an AAC `.m4a`
 * written with ExtAudioFile — closed deterministically on [stop], unlike `AVAudioFile`, whose
 * `close()` needs iOS 18. Same surface as [IosAudioRecorder] (start/stop/cancel/level).
 */
internal class IosLiveNoteRecorder {

    private var engine: AVAudioEngine? = null
    private var file: ExtAudioFileRef? = null
    private var outputPath: String? = null
    @Volatile private var framesWritten = 0L
    @Volatile private var lastLevel = 0f

    val isRecording: Boolean get() = engine != null

    fun start(onPcm: ((ByteArray) -> Unit)? = null): Boolean {
        if (engine != null) return true
        val session = AVAudioSession.sharedInstance()
        if (session.recordPermission() != AVAudioSessionRecordPermissionGranted) {
            session.requestRecordPermission { }
            return false
        }
        return try {
            session.setCategory(AVAudioSessionCategoryPlayAndRecord, null)
            session.setActive(true, null)
            val e = AVAudioEngine()
            val input = e.inputNode
            val inFormat = input.outputFormatForBus(0u)
            if (inFormat.sampleRate <= 0.0 || inFormat.channelCount == 0u) return false
            val outFormat = AVAudioFormat(
                commonFormat = AVAudioPCMFormatInt16,
                sampleRate = STREAM_RATE,
                channels = 1u,
                interleaved = true,
            )
            val converter = AVAudioConverter(fromFormat = inFormat, toFormat = outFormat)
            val path = NSTemporaryDirectory() + "voice_${NSUUID().UUIDString}.m4a"
            val ref = createAacFile(path, outFormat) ?: return false
            framesWritten = 0
            lastLevel = 0f
            input.installTapOnBus(0u, bufferSize = 4096u, format = inFormat) { buffer, _ ->
                if (buffer != null) onBuffer(buffer, converter, outFormat, ref, onPcm)
            }
            e.prepare()
            if (!e.startAndReturnError(null)) {
                input.removeTapOnBus(0u)
                ExtAudioFileDispose(ref)
                NSFileManager.defaultManager.removeItemAtPath(path, null)
                return false
            }
            engine = e
            file = ref
            outputPath = path
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun onBuffer(
        buffer: AVAudioPCMBuffer,
        converter: AVAudioConverter,
        outFormat: AVAudioFormat,
        ref: ExtAudioFileRef,
        onPcm: ((ByteArray) -> Unit)?,
    ) {
        val inRate = buffer.format.sampleRate
        val capacity = (buffer.frameLength.toDouble() * STREAM_RATE / inRate).toUInt() + 64u
        val out = AVAudioPCMBuffer(pCMFormat = outFormat, frameCapacity = capacity)
        var consumed = false
        converter.convertToBuffer(out, error = null) { _, status: CPointer<LongVar>? ->
            if (consumed) {
                status?.set(0, AVAudioConverterInputStatus_NoDataNow)
                null
            } else {
                consumed = true
                status?.set(0, AVAudioConverterInputStatus_HaveData)
                buffer
            }
        }
        val frames = out.frameLength
        if (frames == 0u) return
        ExtAudioFileWriteAsync(ref, frames, out.audioBufferList)
        framesWritten += frames.toLong()
        val samples = out.int16ChannelData?.get(0) ?: return
        var sum = 0.0
        for (i in 0 until frames.toInt()) {
            val v = samples[i] / 32768.0
            sum += v * v
        }
        val rms = sqrt(sum / frames.toInt())
        val db = if (rms > 0) 20 * log10(rms) else -160.0
        // Same scale as IosAudioRecorder.level(): -50 dB and quieter is zero.
        lastLevel = ((db.toFloat() + 50f) / 50f).coerceIn(0f, 1f)
        if (onPcm != null) {
            val bytes = samples.reinterpret<ByteVar>().readBytes(frames.toInt() * 2)
            runCatching { onPcm(bytes) }
        }
    }

    /** Stops and returns the `.m4a` path; null when nothing was recorded. */
    fun stop(): String? {
        val e = engine ?: return null
        e.inputNode.removeTapOnBus(0u)
        e.stop()
        engine = null
        file?.let { ExtAudioFileDispose(it) }
        file = null
        val path = outputPath
        outputPath = null
        if (framesWritten == 0L) {
            path?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) }
            return null
        }
        return path
    }

    /** Level 0..1 of the latest buffer, for the recording meter. */
    fun level(): Float = if (engine == null) 0f else lastLevel

    fun cancel() {
        stop()?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) }
    }
}

/** AAC `.m4a` at 16 kHz mono, fed with [clientFormat] buffers (converted by ExtAudioFile). */
private fun createAacFile(path: String, clientFormat: AVAudioFormat): ExtAudioFileRef? = memScoped {
    val url = CFBridgingRetain(NSURL.fileURLWithPath(path)) as CFURLRef?
    val aac = alloc<AudioStreamBasicDescription>().apply {
        mSampleRate = STREAM_RATE
        mFormatID = kAudioFormatMPEG4AAC
        mChannelsPerFrame = 1u
        mFramesPerPacket = 1024u
    }
    val out = alloc<ExtAudioFileRefVar>()
    val status = ExtAudioFileCreateWithURL(url, kAudioFileM4AType, aac.ptr, null, kAudioFileFlags_EraseFile, out.ptr)
    url?.let { CFRelease(it) }
    val ref = out.value
    if (status != 0 || ref == null) return@memScoped null
    val set = ExtAudioFileSetProperty(
        ref,
        kExtAudioFileProperty_ClientDataFormat,
        sizeOf<AudioStreamBasicDescription>().convert(),
        clientFormat.streamDescription,
    )
    // The first async write (0 frames) allocates its buffers off the audio thread.
    if (set != 0 || ExtAudioFileWriteAsync(ref, 0u, null) != 0) {
        ExtAudioFileDispose(ref)
        return@memScoped null
    }
    ref
}
