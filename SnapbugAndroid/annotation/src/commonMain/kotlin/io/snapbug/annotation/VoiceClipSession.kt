package io.snapbug.annotation

/** How voice recording answers a new arrow/rect: one mark per clip. */
sealed interface VoiceClaim {
    /** Not recording: the mark has no voice. */
    data object NotRecording : VoiceClaim

    /** The mark gets clip [clip]: all of the clip's speech is its voice. */
    data class Clip(val clip: Int) : VoiceClaim

    /** The running clip already has a mark: the gesture creates none and "Next mark" blinks. */
    data object Rejected : VoiceClaim
}

/** Speech target on the plaque: "→ mark [number]"; [claimed] means the clip's mark is already drawn (✓). */
data class VoiceTarget(val number: Int, val claimed: Boolean)

/**
 * Target of the running clip [clip]: the number of the mark it already owns, otherwise the number
 * a new mark would get (end of the list + 1). `null` when not recording.
 */
fun voiceTarget(annotations: List<Annotation>, clip: Int?): VoiceTarget? {
    if (clip == null) return null
    val owned = annotations.indexOfFirst { it.voiceClip == clip }
    return if (owned >= 0) VoiceTarget(owned + 1, claimed = true) else VoiceTarget(annotations.size + 1, claimed = false)
}

/** How a clip ended: keep the file ([Kept]) or delete it ([Discarded]). */
sealed interface ClipEnd {
    val clip: Int

    data class Kept(override val clip: Int) : ClipEnd
    data class Discarded(override val clip: Int) : ClipEnd
}

/**
 * Voice clips on the annotation screen: pure, hardware-free state shared by Android and iOS.
 * The platform writes the clip file under index [nextClip] (or [currentClip] for the running one),
 * calls [start]/[stop] and does with the file what [stop] returns. Mark ownership isn't stored:
 * it is visible through `voiceClip` in the mark list, so undo and delete free the clip by themselves.
 *
 * Start order: the platform first starts the recorder into the [nextClip] file, and only if it
 * started calls [start]. Otherwise the session would treat a clip as running without a file: it
 * would hand it marks, and [canStart] would stay `false` until Stop. "Next mark" is [stop] followed
 * by the same start sequence. If the new recorder fails (or [canStart] is `false` at the limit),
 * recording simply stops.
 *
 * Before sending, call [pack]: it walks every issued index, discarded ones included.
 *
 * The clip index is a monotonic counter: [start] never reuses the index of a discarded
 * ([ClipEnd.Discarded]) clip, even a just-discarded one. Reuse is dangerous: the platform would have
 * to delete the discarded file and immediately record a new one at the same path (`voice/<i>.m4a`);
 * if the delete and the new write race asynchronously (different dispatchers/queues, an unflushed
 * recorder), the fresh recording can be wiped or inherit a stub of the old one. `packVoiceClips`
 * compacts indices before sending anyway, so reuse saves nothing.
 *
 * [maxClips] caps the index itself (how many clips were ever STARTED), not the number kept
 * (`keptClips`), so the index from [start] never leaves `0 until maxClips`, which
 * `PackagePaths.voiceClip` requires (`voice/<i>.m4a`, `i` in 0..63). Capping only `keptClips` would
 * let the index run out of range after many empty "Next mark" presses (all Discarded), and
 * `PackagePaths.voiceClip` would throw while recording, before any packing. The cost: a user who
 * taps "Next mark" idly dozens of times may hit the cap before actually keeping 64 clips.
 */
class VoiceClipSession(
    private val now: () -> Long,
    private val maxTotalMs: Long,
    private val minMarklessClipMs: Long,
    private val maxClips: Int,
) {
    private var startedAt: Long? = null
    private var startedClip: Int? = null
    private var keptMs = 0L

    /** Monotonic counter of issued indices; grows on both [ClipEnd.Kept] and [ClipEnd.Discarded]. */
    private var allocated: Int = 0

    /** Number of kept clips. Not an index range (indices are monotonic); use [pack] for packing. */
    internal var keptClips: Int = 0
        private set

    val isRecording: Boolean get() = startedAt != null

    /**
     * Index the next [start] returns. Monotonic: never repeats, even after [ClipEnd.Discarded].
     * While recording it already points PAST the running clip; the current one is [currentClip].
     */
    val nextClip: Int get() = allocated

    /** The running clip; `null` when recording is stopped. */
    val currentClip: Int? get() = startedClip

    fun clipElapsedMs(): Long = startedAt?.let { now() - it } ?: 0L

    /** Kept clips plus the running one; the limit applies to this sum. */
    fun totalMs(): Long = keptMs + clipElapsedMs()

    fun limitReached(): Boolean = totalMs() >= maxTotalMs

    /** Not recording, total duration not exhausted and index range not exhausted (see class KDoc). */
    fun canStart(): Boolean = !isRecording && keptMs < maxTotalMs && allocated < maxClips

    /** @return the index of the started clip, or `null` if it can't start. */
    fun start(): Int? {
        if (!canStart()) return null
        val clip = allocated
        allocated += 1
        startedAt = now()
        startedClip = clip
        return clip
    }

    /** Closes the running clip. A short clip without a mark is an accidental tap and is discarded. */
    fun stop(annotations: List<Annotation>): ClipEnd? {
        val started = startedAt ?: return null
        val clip = startedClip ?: return null
        startedAt = null
        startedClip = null
        val duration = now() - started
        if (annotations.none { it.voiceClip == clip } && duration < minMarklessClipMs) return ClipEnd.Discarded(clip)
        keptMs += duration
        keptClips += 1
        return ClipEnd.Kept(clip)
    }

    /** Who gets a new arrow/rect. Text and blur never come here: they have no voice. */
    fun claim(annotations: List<Annotation>): VoiceClaim {
        val clip = currentClip ?: return VoiceClaim.NotRecording
        return if (annotations.any { it.voiceClip == clip }) VoiceClaim.Rejected else VoiceClaim.Clip(clip)
    }

    /** "✕": all clips are discarded and the platform deletes their files; the index counter resets too. */
    fun reset() {
        startedAt = null
        startedClip = null
        keptMs = 0L
        keptClips = 0
        allocated = 0
    }

    /**
     * Snapshot before an undoable edit (the markup editor over the report sheet): [rollback] to it
     * discards everything recorded afterwards. Take it while not recording.
     */
    fun checkpoint(): VoiceCheckpoint = VoiceCheckpoint(allocated = allocated, keptMs = keptMs, keptClips = keptClips)

    /**
     * "✕" on an edit: clips started after [to] are discarded, and the platform deletes their files by
     * the returned indices (the running clip is among them; the platform stops its recorder itself).
     * Total duration and kept count revert to the snapshot. The index counter does NOT roll back:
     * indices are never reused (see class KDoc), and discarded clips without a file drop out in [pack].
     */
    fun rollback(to: VoiceCheckpoint): List<Int> {
        startedAt = null
        startedClip = null
        keptMs = to.keptMs
        keptClips = to.keptClips
        return (to.allocated until allocated).toList()
    }

    /**
     * Before sending: walks ALL issued indices `0 until nextClip`. Indices are monotonic and a kept
     * clip may come after a discarded one, so `keptClips` is wrong here. A discarded clip has no
     * file, so [hasFile] returns `false` and it drops out. The rest get consecutive indices `0..n-1`
     * and the marks' references are rewritten (see [packVoiceClips]).
     */
    fun pack(hasFile: (Int) -> Boolean, annotations: List<Annotation>): PackedVoiceClips =
        packVoiceClips(clipCount = allocated, hasFile = hasFile, annotations = annotations)
}

/** Snapshot from [VoiceClipSession.checkpoint]; [VoiceClipSession.rollback] reverts an edit to it. */
class VoiceCheckpoint internal constructor(
    internal val allocated: Int,
    internal val keptMs: Long,
    internal val keptClips: Int,
)

/** Clips for the report: [clips] are old indices in the new order; marks reference the new ones. */
data class PackedVoiceClips(val clips: List<Int>, val annotations: List<Annotation>)

/**
 * Before sending: a clip without a file (the recorder wrote nothing) drops out, the rest get
 * consecutive indices `0..n-1` and the marks' references are rewritten; the dropped clip's mark
 * loses its voice. Otherwise the manifest would reference a `voice/<i>.m4a` missing from the
 * package. Platforms call [VoiceClipSession.pack], which passes the right [clipCount].
 */
internal fun packVoiceClips(clipCount: Int, hasFile: (Int) -> Boolean, annotations: List<Annotation>): PackedVoiceClips {
    val kept = (0 until clipCount).filter(hasFile)
    val newIndex = kept.withIndex().associate { (new, old) -> old to new }
    return PackedVoiceClips(
        clips = kept,
        annotations = annotations.map { a -> a.voiceClip?.let { a.withVoiceClip(newIndex[it]) } ?: a },
    )
}
