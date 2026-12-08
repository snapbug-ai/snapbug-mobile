package io.snapbug.annotation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceClipSessionTest {

    private var now = 0L
    private fun session(maxTotalMs: Long = 300_000, maxClips: Int = 64) =
        VoiceClipSession(now = { now }, maxTotalMs = maxTotalMs, minMarklessClipMs = 500, maxClips = maxClips)

    private fun arrow(clip: Int?) = Annotation.Arrow(0f, 0f, 10f, 10f, voiceClip = clip)
    private fun rect(clip: Int?) = Annotation.Rect(0f, 0f, 5f, 5f, voiceClip = clip)
    private val text = Annotation.TextLabel(1f, 1f, "t")

    @Test
    fun `without recording a new mark gets no voice`() {
        assertEquals(VoiceClaim.NotRecording, session().claim(emptyList()))
    }

    @Test
    fun `one mark per clip - a second arrow or rect in the same clip is rejected`() {
        val s = session()
        assertEquals(0, s.start())
        assertEquals(VoiceClaim.Clip(0), s.claim(listOf(text)))
        assertEquals(VoiceClaim.Rejected, s.claim(listOf(arrow(0))))
        assertEquals(VoiceClaim.Rejected, s.claim(listOf(rect(0), text)))
    }

    @Test
    fun `undoing the mark of the clip frees the clip`() {
        val s = session()
        s.start()
        val marks = mutableListOf<Annotation>(arrow(0))
        assertEquals(VoiceClaim.Rejected, s.claim(marks))
        marks.removeAt(0)
        assertEquals(VoiceClaim.Clip(0), s.claim(marks))
    }

    @Test
    fun `next mark closes the clip and the new one takes the next index`() {
        val s = session()
        s.start(); now = 3_000
        assertEquals(ClipEnd.Kept(0), s.stop(listOf(arrow(0))))
        assertEquals(1, s.start())
        assertEquals(VoiceClaim.Clip(1), s.claim(listOf(arrow(0))))
        assertEquals(1, s.keptClips)
    }

    @Test
    fun `a short clip without a mark is discarded and its index is never reused`() {
        val s = session()
        s.start(); now = 499
        assertEquals(ClipEnd.Discarded(0), s.stop(emptyList()))
        assertEquals(0, s.keptClips)
        // Переиспользование индекса 0 было бы гонкой файлов на платформе (I1) — следующий клип
        // получает 1, даже хотя 0 ни на что не ссылается.
        assertEquals(1, s.start())
    }

    @Test
    fun `a short clip that owns a mark and a long markless clip are both kept`() {
        val s = session()
        s.start(); now = 200
        assertEquals(ClipEnd.Kept(0), s.stop(listOf(rect(0))))
        s.start(); now = 1_200
        assertEquals(ClipEnd.Kept(1), s.stop(listOf(rect(0))))
        assertEquals(2, s.keptClips)
        assertEquals(1_200, s.totalMs())
    }

    @Test
    fun `stop without recording is a no-op`() {
        assertNull(session().stop(emptyList()))
    }

    @Test
    fun `the five minute cap is on the sum of clips`() {
        val s = session(maxTotalMs = 10_000)
        s.start(); now = 6_000; s.stop(listOf(arrow(0)))
        s.start(); now = 9_000
        assertFalse(s.limitReached())
        now = 10_000
        assertTrue(s.limitReached())
        s.stop(listOf(arrow(0)))
        assertFalse(s.canStart())
        assertNull(s.start())
    }

    @Test
    fun `no more clips than the package can carry`() {
        val s = session(maxClips = 2)
        repeat(2) { s.start(); now += 1_000; s.stop(emptyList()) }
        assertFalse(s.canStart())
        assertNull(s.start())
    }

    @Test
    fun `reset forgets every clip`() {
        val s = session()
        s.start(); now = 1_000; s.stop(emptyList())
        s.reset()
        assertEquals(0, s.keptClips)
        assertEquals(0, s.totalMs())
        assertFalse(s.isRecording)
    }

    @Test
    fun `target is the number a new mark would get - then the owned mark with a check`() {
        assertNull(voiceTarget(listOf(arrow(null)), clip = null))
        assertEquals(VoiceTarget(3, claimed = false), voiceTarget(listOf(arrow(null), text), clip = 0))
        assertEquals(VoiceTarget(2, claimed = true), voiceTarget(listOf(arrow(null), rect(1), text), clip = 1))
        // Удалили отметку перед ней — номер сдвигается вместе со списком.
        assertEquals(VoiceTarget(1, claimed = true), voiceTarget(listOf(rect(1), text), clip = 1))
    }

    @Test
    fun `packing drops clips without a file and renumbers the rest in order`() {
        val packed = packVoiceClips(
            clipCount = 3,
            hasFile = { it != 1 },
            annotations = listOf(arrow(2), rect(1), arrow(0), text),
        )
        assertEquals(listOf(0, 2), packed.clips)
        assertEquals(listOf(1, null, 0, null), packed.annotations.map { it.voiceClip })
        assertEquals(text, packed.annotations[3])
    }

    @Test
    fun `withVoiceClip leaves marks without voice untouched`() {
        assertEquals(text, text.withVoiceClip(3))
        assertEquals(4, arrow(null).withVoiceClip(4).voiceClip)
        assertNull(rect(2).withVoiceClip(null).voiceClip)
    }

    @Test
    fun `next mark pressed twice quickly never reuses an index`() {
        val s = session()
        assertEquals(0, s.start())
        now = 100 // короткий клип без отметки — первое «Следующая отметка» выбрасывает его
        assertEquals(ClipEnd.Discarded(0), s.stop(emptyList()))
        assertEquals(1, s.start())
        now = 150 // и второе тоже
        assertEquals(ClipEnd.Discarded(1), s.stop(emptyList()))
        assertEquals(2, s.start())
        assertEquals(0, s.keptClips)
        assertEquals(3, s.nextClip)
    }

    @Test
    fun `next mark at the limit stops the clip and does not start a new one`() {
        val s = session(maxTotalMs = 1_000)
        s.start(); now = 1_000
        assertEquals(ClipEnd.Kept(0), s.stop(listOf(arrow(0))))
        assertFalse(s.canStart())
        assertNull(s.start())
        assertFalse(s.isRecording)
    }

    @Test
    fun `discarded clip before a kept one is still packed with its mark relinked`() {
        val s = session()
        s.start(); now = 100
        assertEquals(ClipEnd.Discarded(0), s.stop(emptyList()))
        assertEquals(1, s.start()); now = 2_000
        val marks = listOf(text, arrow(1))
        assertEquals(ClipEnd.Kept(1), s.stop(marks))
        val files = setOf(1) // файл клипа 0 удалён вместе с выброшенным клипом
        val packed = s.pack(hasFile = { it in files }, annotations = marks)
        assertEquals(listOf(1), packed.clips)
        assertEquals(listOf(null, 0), packed.annotations.map { it.voiceClip })
    }

    @Test
    fun `reset while recording stops and forgets everything`() {
        val s = session()
        s.start(); now = 1_000
        s.reset()
        assertFalse(s.isRecording)
        assertNull(s.currentClip)
        assertEquals(0, s.keptClips)
        assertEquals(0, s.totalMs())
        assertEquals(0, s.nextClip)
        assertEquals(0, s.start())
    }

    @Test
    fun `target returns to unclaimed after the owned mark is removed mid-clip`() {
        val marks = mutableListOf<Annotation>(arrow(0), text)
        assertEquals(VoiceTarget(1, claimed = true), voiceTarget(marks, clip = 0))
        marks.removeAt(0)
        assertEquals(VoiceTarget(2, claimed = false), voiceTarget(marks, clip = 0))
    }

    @Test
    fun `packing a mark with an out of range clip index drops its voice`() {
        val packed = packVoiceClips(
            clipCount = 2,
            hasFile = { true },
            annotations = listOf(arrow(5), text),
        )
        assertEquals(listOf(0, 1), packed.clips)
        assertEquals(listOf(null, null), packed.annotations.map { it.voiceClip })
    }

    @Test
    fun `rollback drops the clips recorded after the checkpoint and keeps the earlier ones`() {
        val s = session()
        s.start(); now = 2_000
        assertEquals(ClipEnd.Kept(0), s.stop(listOf(arrow(0))))
        val before = s.checkpoint()
        // Правка в редакторе: ещё два клипа, второй — идущий в момент ✕.
        now = 3_000; s.start(); now = 5_000
        assertEquals(ClipEnd.Kept(1), s.stop(listOf(arrow(0), arrow(1))))
        s.start(); now = 6_000
        assertEquals(listOf(1, 2), s.rollback(before))
        assertFalse(s.isRecording)
        assertEquals(1, s.keptClips)
        assertEquals(2_000, s.totalMs())
        // Индекс не переиспользуется, а выброшенные клипы без файла при упаковке выпадают.
        assertEquals(3, s.nextClip)
        val packed = s.pack(hasFile = { it == 0 }, annotations = listOf(arrow(0)))
        assertEquals(listOf(0), packed.clips)
    }

    @Test
    fun `rollback with nothing recorded after the checkpoint drops nothing`() {
        val s = session()
        val before = s.checkpoint()
        assertEquals(emptyList(), s.rollback(before))
        assertEquals(0, s.start())
    }
}
