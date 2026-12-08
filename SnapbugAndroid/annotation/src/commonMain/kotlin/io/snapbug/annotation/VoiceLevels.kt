package io.snapbug.annotation

import kotlin.math.log10

/**
 * The live voice meter (SNA-272): a row of [VOICE_METER_BARS] thin bars under «● Recording 0:07»,
 * as on the landing's voice-note sheet, but driven by the real microphone. The pure part lives here
 * so Android (`MediaRecorder.getMaxAmplitude`) and iOS (`AVAudioRecorder.averagePower`) share it.
 */
const val VOICE_METER_BARS: Int = 26

/** Bar height range, dp: silence draws the low stub, a full level the tall bar. */
const val VOICE_METER_MIN_BAR_DP: Float = 4f
const val VOICE_METER_MAX_BAR_DP: Float = 28f

/** How often hosts poll the microphone level, ms (~16 Hz — smooth enough, cheap on the main thread). */
const val VOICE_METER_POLL_MS: Long = 60L

/**
 * Below this the meter shows silence. Room noise on a phone mic sits around -50…-45 dBFS, speech
 * at -30…-10: a 45 dB window keeps quiet speech visible and the floor still.
 */
const val VOICE_METER_FLOOR_DB: Float = -45f

/**
 * A level in dBFS (0 = full scale, negative below it) → 0..1 on a log scale: [floorDb] and below
 * is 0, 0 dBFS is 1. iOS `averagePower(forChannel:)` gives dBFS directly.
 */
fun voiceLevelFromDecibels(db: Float, floorDb: Float = VOICE_METER_FLOOR_DB): Float {
    if (db.isNaN() || db <= floorDb) return 0f
    return ((db - floorDb) / -floorDb).coerceIn(0f, 1f)
}

/**
 * Peak amplitude since the last read (Android `MediaRecorder.getMaxAmplitude`, 0..32767) → 0..1 on
 * the same log scale as [voiceLevelFromDecibels]. A linear amplitude sits near zero for most of
 * speech; decibels follow what the ear hears.
 */
fun voiceLevelFromAmplitude(amplitude: Int, fullScale: Int = 32767, floorDb: Float = VOICE_METER_FLOOR_DB): Float {
    if (amplitude <= 0 || fullScale <= 0) return 0f
    val db = 20f * log10(amplitude.coerceAtMost(fullScale).toFloat() / fullScale)
    return voiceLevelFromDecibels(db, floorDb)
}

/** Bar height in dp for a level 0..1. */
fun voiceBarHeightDp(level: Float): Float =
    VOICE_METER_MIN_BAR_DP + (VOICE_METER_MAX_BAR_DP - VOICE_METER_MIN_BAR_DP) * level.coerceIn(0f, 1f)

/** «m:ss» of the recording timer («0:07», «1:05»). */
fun formatVoiceTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}

/**
 * The last [size] levels in a ring buffer: [push] adds the newest on the right, the oldest falls
 * off the left — the meter scrolls right to left. [levels] is always [size] long: before the
 * buffer fills, the missing (older) slots on the left are silence.
 */
class VoiceLevelHistory(val size: Int = VOICE_METER_BARS) {
    init {
        require(size > 0) { "size must be positive" }
    }

    private val buffer = FloatArray(size)
    private var next = 0
    private var count = 0

    /** Appends a level (clamped to 0..1, NaN = silence). */
    fun push(level: Float) {
        buffer[next] = if (level.isNaN()) 0f else level.coerceIn(0f, 1f)
        next = (next + 1) % size
        if (count < size) count++
    }

    /** Oldest → newest, exactly [size] values; a new list each call (safe to hand to Compose state). */
    fun levels(): List<Float> = List(size) { i ->
        val fromEnd = size - i // 1 = newest
        if (fromEnd > count) 0f else buffer[(next - fromEnd + size) % size]
    }

    /** Back to silence — on stop, so the next recording starts flat. */
    fun clear() {
        buffer.fill(0f)
        next = 0
        count = 0
    }
}
