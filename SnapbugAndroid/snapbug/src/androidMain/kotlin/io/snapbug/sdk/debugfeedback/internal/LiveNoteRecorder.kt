package io.snapbug.sdk.debugfeedback.internal

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.util.Log
import io.snapbug.annotation.voiceLevelFromAmplitude
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

private const val TAG = "SnapbugDebugFeedback"
private const val SAMPLE_RATE = 16_000
private const val READ_BYTES = 3_200 // 100 ms of PCM16 mono
private const val AAC_BIT_RATE = 32_000
private const val CODEC_TIMEOUT_US = 10_000L

/**
 * Voice-note recorder with one microphone client feeding two sinks: the PCM16 LE 16 kHz mono
 * stream for live dictation ([start]'s `onPcm`, called on the recording thread) and an AAC `.m4a`
 * file (MediaCodec + MediaMuxer) that ships in the report as before. Same surface as
 * [AudioRecorderHelper]; [level] keeps the meter working.
 */
internal class LiveNoteRecorder {

    private var thread: Thread? = null
    private var outputFile: File? = null
    @Volatile private var running = false
    @Volatile private var produced = false
    private val peak = AtomicInteger(0)

    val isRecording: Boolean get() = thread != null

    @SuppressLint("MissingPermission") // callers ask for RECORD_AUDIO first
    fun start(context: Context, taskId: String, onPcm: ((ByteArray) -> Unit)? = null): File? {
        if (thread != null) return outputFile
        val dir = File(context.cacheDir, "snapbug-debug-feedback").apply { mkdirs() }
        val file = File(dir, "$taskId.m4a")
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return null
        var record: AudioRecord? = null
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, READ_BYTES * 4),
            )
            check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord not initialized" }
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, READ_BYTES * 2)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            record.startRecording()
            // Another app holding the microphone leaves the recorder stopped instead of failing.
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone busy" }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start the voice note recorder", t)
            runCatching { record?.release() }
            runCatching { codec?.release() }
            runCatching { muxer?.release() }
            runCatching { file.delete() }
            return null
        }
        running = true
        produced = false
        peak.set(0)
        outputFile = file
        val r = record!!
        val c = codec!!
        val m = muxer!!
        thread = Thread({ loop(r, c, m, file, onPcm) }, "snapbug-voice-note").apply { start() }
        return file
    }

    private fun loop(record: AudioRecord, codec: MediaCodec, muxer: MediaMuxer, file: File, onPcm: ((ByteArray) -> Unit)?) {
        val encoder = AacMuxer(codec, muxer)
        val buffer = ByteArray(READ_BYTES)
        try {
            while (running) {
                val n = record.read(buffer, 0, buffer.size)
                if (n < 0) {
                    Log.w(TAG, "AudioRecord.read failed: $n")
                    break
                }
                if (n == 0) continue
                val pcm = buffer.copyOf(n - n % 2)
                peak.accumulateAndGet(peakOf(pcm)) { a, b -> maxOf(a, b) }
                if (onPcm != null) runCatching { onPcm(pcm) }.onFailure { Log.w(TAG, "live dictation sink failed", it) }
                encoder.encode(pcm)
            }
            encoder.finish()
        } catch (t: Throwable) {
            Log.e(TAG, "Voice note recording failed", t)
        } finally {
            runCatching { record.stop() }
            record.release()
            runCatching { codec.stop() }
            codec.release()
            produced = encoder.muxerStarted && runCatching { muxer.stop() }.isSuccess
            runCatching { muxer.release() }
            if (!produced) file.delete()
        }
    }

    /** Stops and returns the file; null or a missing file when nothing was recorded. */
    fun stop(): File? {
        val t = thread ?: return null
        running = false
        runCatching { t.join(3_000) }
        thread = null
        val file = outputFile
        outputFile = null
        return file?.takeIf { produced && it.exists() }
    }

    /** Volume peak since the previous call, 0..1, same log scale as [AudioRecorderHelper.level]. */
    fun level(): Float = voiceLevelFromAmplitude(peak.getAndSet(0))

    fun cancel() {
        stop()?.delete()
    }
}

private fun peakOf(pcm: ByteArray): Int {
    var max = 0
    var i = 0
    while (i + 1 < pcm.size) {
        val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
        val a = abs(sample.toShort().toInt())
        if (a > max) max = a
        i += 2
    }
    return minOf(max, 32_767)
}

/** Feeds PCM16 into the AAC encoder and writes its output into the MP4 muxer. */
private class AacMuxer(private val codec: MediaCodec, private val muxer: MediaMuxer) {
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var samples = 0L
    var muxerStarted = false
        private set

    fun encode(pcm: ByteArray) {
        var offset = 0
        while (offset < pcm.size) {
            val index = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (index < 0) {
                drain(false)
                continue
            }
            val input = codec.getInputBuffer(index)!!
            input.clear()
            val n = minOf(input.remaining(), pcm.size - offset)
            input.put(pcm, offset, n)
            codec.queueInputBuffer(index, 0, n, samples * 1_000_000L / SAMPLE_RATE, 0)
            samples += n / 2
            offset += n
            drain(false)
        }
    }

    fun finish() {
        var queued = false
        repeat(50) {
            if (queued) return@repeat
            val index = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, samples * 1_000_000L / SAMPLE_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                queued = true
            } else {
                drain(false)
            }
        }
        if (queued) drain(true)
    }

    private fun drain(untilEnd: Boolean) {
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!untilEnd || ++idle > 100) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                index >= 0 -> {
                    val output = codec.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (output != null && info.size > 0 && muxerStarted && !config) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        muxer.writeSampleData(track, output, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
}
