package io.snapbug.annotation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceLevelsTest {

    @Test
    fun `history is always full width - silence on the left until it fills`() {
        val h = VoiceLevelHistory(4)
        assertEquals(listOf(0f, 0f, 0f, 0f), h.levels())
        h.push(0.5f)
        h.push(1f)
        assertEquals(listOf(0f, 0f, 0.5f, 1f), h.levels())
    }

    @Test
    fun `newest enters on the right and the oldest falls off the left`() {
        val h = VoiceLevelHistory(3)
        listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f).forEach(h::push)
        assertEquals(listOf(0.3f, 0.4f, 0.5f), h.levels())
    }

    @Test
    fun `default width is the landing's 26 bars`() {
        assertEquals(26, VoiceLevelHistory().levels().size)
    }

    @Test
    fun `levels are clamped and NaN is silence`() {
        val h = VoiceLevelHistory(3)
        h.push(-1f)
        h.push(2f)
        h.push(Float.NaN)
        assertEquals(listOf(0f, 1f, 0f), h.levels())
    }

    @Test
    fun `clear resets to silence and starts over`() {
        val h = VoiceLevelHistory(3)
        listOf(0.4f, 0.6f, 0.8f).forEach(h::push)
        h.clear()
        assertEquals(listOf(0f, 0f, 0f), h.levels())
        h.push(0.9f)
        assertEquals(listOf(0f, 0f, 0.9f), h.levels())
    }

    @Test
    fun `amplitude maps on a log scale - full scale is 1 and silence and the floor are 0`() {
        assertEquals(1f, voiceLevelFromAmplitude(32767), 1e-4f)
        assertEquals(0f, voiceLevelFromAmplitude(0))
        assertEquals(0f, voiceLevelFromAmplitude(-5))
        // -45 dBFS ≈ 184 / 32767: at the floor.
        assertEquals(0f, voiceLevelFromAmplitude(150))
        // -20 dBFS (a tenth of full scale) is well past the middle on a 45 dB window: 25/45.
        assertEquals(25f / 45f, voiceLevelFromAmplitude(3277), 1e-2f)
        // Above full scale is clamped.
        assertEquals(1f, voiceLevelFromAmplitude(40000), 1e-4f)
    }

    @Test
    fun `quiet speech is visible - log scale lifts it far above the linear ratio`() {
        val amplitude = 1000 // ~3% of full scale linearly
        assertTrue(voiceLevelFromAmplitude(amplitude) > 0.3f)
    }

    @Test
    fun `decibels map linearly between floor and 0 dBFS`() {
        assertEquals(1f, voiceLevelFromDecibels(0f))
        assertEquals(1f, voiceLevelFromDecibels(3f))
        assertEquals(0.5f, voiceLevelFromDecibels(-22.5f), 1e-4f)
        assertEquals(0f, voiceLevelFromDecibels(-45f))
        assertEquals(0f, voiceLevelFromDecibels(-160f))
        assertEquals(0f, voiceLevelFromDecibels(Float.NaN))
    }

    @Test
    fun `bar heights span 4 to 28 dp`() {
        assertEquals(4f, voiceBarHeightDp(0f))
        assertEquals(28f, voiceBarHeightDp(1f))
        assertEquals(16f, voiceBarHeightDp(0.5f))
        assertEquals(28f, voiceBarHeightDp(3f))
    }

    @Test
    fun `timer reads m colon ss`() {
        assertEquals("0:00", formatVoiceTime(0))
        assertEquals("0:07", formatVoiceTime(7))
        assertEquals("1:05", formatVoiceTime(65))
        assertEquals("0:00", formatVoiceTime(-3))
    }
}
