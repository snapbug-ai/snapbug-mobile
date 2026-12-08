package io.snapbug.annotation

/** Ответ записи голоса на новую стрелку/рамку: одна отметка на клип. */
sealed interface VoiceClaim {
    /** Запись не идёт: отметка без голоса — как раньше, с диалогом комментария. */
    data object NotRecording : VoiceClaim

    /** Отметка получает клип [clip]: вся его речь — её голос. */
    data class Clip(val clip: Int) : VoiceClaim

    /** В идущем клипе отметка уже есть: жест отметку не создаёт, «Следующая отметка» мигает. */
    data object Rejected : VoiceClaim
}

/** Адресат речи на плашке: «→ отметка [number]»; [claimed] — отметка в клипе уже нарисована (✓). */
data class VoiceTarget(val number: Int, val claimed: Boolean)

/**
 * Адресат идущего клипа [clip]: номер отметки, которая ему уже принадлежит, иначе номер,
 * который получит новая отметка (позиция в конце списка + 1). `null` — запись не идёт.
 */
fun voiceTarget(annotations: List<Annotation>, clip: Int?): VoiceTarget? {
    if (clip == null) return null
    val owned = annotations.indexOfFirst { it.voiceClip == clip }
    return if (owned >= 0) VoiceTarget(owned + 1, claimed = true) else VoiceTarget(annotations.size + 1, claimed = false)
}

/** Чем кончился клип: файл оставить ([Kept]) или удалить ([Discarded]). */
sealed interface ClipEnd {
    val clip: Int

    data class Kept(override val clip: Int) : ClipEnd
    data class Discarded(override val clip: Int) : ClipEnd
}

/**
 * Клипы голоса на экране аннотации — чистое состояние без железа, общее для Android и iOS.
 * Платформа пишет файл клипа под индексом [nextClip] (или [currentClip] для идущего), зовёт
 * [start]/[stop] и делает с файлом то, что вернул [stop]. Владение отметкой не хранится
 * — его видно по `voiceClip` в списке отметок, поэтому undo и удаление освобождают клип сами.
 *
 * Порядок старта: сначала платформа запускает рекордер в файл клипа [nextClip], и только если
 * он стартовал — зовёт [start]. Иначе сессия считала бы клип идущим без файла: отдавала бы ему
 * отметки, а [canStart] был бы `false` до «Стоп». «Следующая отметка» — это [stop], затем тот
 * же старт: закрыть рекордер, запустить новый в файл [nextClip], при успехе — [start]. Если
 * новый не стартовал (или [canStart] — `false` на лимите/капе), запись просто остановлена.
 *
 * Перед отправкой — [pack]: он перебирает все выданные индексы, включая выброшенные.
 *
 * Индекс клипа — монотонный счётчик: каждый [start] выдаёт новый индекс и никогда не
 * переиспользует индекс выброшенного ([ClipEnd.Discarded]) клипа, даже если тот был «только
 * что». Переиспользование опасно: платформа должна удалить файл выброшенного клипа и сразу
 * начать запись нового под тем же путём (`voice/<i>.m4a`) — если удаление старого файла и
 * запись нового гонятся асинхронно (разные диспетчеры/очереди, недо-flush рекордера), можно
 * стереть свежую запись или унаследовать огрызок старой. `packVoiceClips` и так сжимает индексы
 * перед отправкой, так что переиспользование не экономит ничего.
 *
 * Лимит [maxClips] ограничивает сам индекс — сколько клипов когда-либо было НАЧАТО, а не
 * сколько сохранено (`keptClips`): так индекс, который выдаёт [start], никогда не выходит за
 * диапазон `0 until maxClips`, который требует `PackagePaths.voiceClip` (`voice/<i>.m4a`,
 * `i` — 0..63). Это самое простое безопасное правило: альтернатива — ограничивать только
 * `keptClips` — позволила бы индексу уйти за диапазон при частых «Следующая отметка» без
 * отметки (сплошные Discarded), и `PackagePaths.voiceClip` бросил бы исключение прямо на
 * записи, до какой-либо упаковки. Цена: пользователь, который нажимает «Следующая отметка»
 * вхолостую десятки раз подряд, может упереться в кап раньше, чем реально сохранит 64 клипа —
 * редкий и приемлемый случай (см. отчёт задачи, Fix round 1 / I1).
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

    /** Монотонный счётчик выданных индексов — растёт и на [ClipEnd.Kept], и на [ClipEnd.Discarded]. */
    private var allocated: Int = 0

    /** Сколько клипов сохранено. Не диапазон индексов (они монотонны) — для упаковки есть [pack]. */
    internal var keptClips: Int = 0
        private set

    val isRecording: Boolean get() = startedAt != null

    /**
     * Индекс, который получит следующий [start]. Монотонный — никогда не повторяется, даже
     * после [ClipEnd.Discarded]. Во время записи уже указывает на клип ПОСЛЕ идущего: это не
     * «текущий» индекс, за текущим — [currentClip].
     */
    val nextClip: Int get() = allocated

    /** Идущий клип; `null` — запись остановлена. */
    val currentClip: Int? get() = startedClip

    fun clipElapsedMs(): Long = startedAt?.let { now() - it } ?: 0L

    /** Сохранённые клипы плюс идущий — на эту сумму действует лимит. */
    fun totalMs(): Long = keptMs + clipElapsedMs()

    fun limitReached(): Boolean = totalMs() >= maxTotalMs

    /** Не идёт запись, не исчерпана секундная сумма и не исчерпан диапазон индекса (см. KDoc класса). */
    fun canStart(): Boolean = !isRecording && keptMs < maxTotalMs && allocated < maxClips

    /** @return индекс начатого клипа или `null`, если начать нельзя. */
    fun start(): Int? {
        if (!canStart()) return null
        val clip = allocated
        allocated += 1
        startedAt = now()
        startedClip = clip
        return clip
    }

    /** Закрывает идущий клип. Короткий клип без отметки — случайное нажатие, выбрасывается. */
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

    /** Кому достанется новая стрелка/рамка. Текст и размытие сюда не ходят — у них нет голоса. */
    fun claim(annotations: List<Annotation>): VoiceClaim {
        val clip = currentClip ?: return VoiceClaim.NotRecording
        return if (annotations.any { it.voiceClip == clip }) VoiceClaim.Rejected else VoiceClaim.Clip(clip)
    }

    /** «✕»: все клипы выброшены, платформа удаляет их файлы — счётчик индекса тоже с нуля. */
    fun reset() {
        startedAt = null
        startedClip = null
        keptMs = 0L
        keptClips = 0
        allocated = 0
    }

    /**
     * Снимок перед правкой, которую можно отменить (редактор разметки поверх шторки отчёта):
     * [rollback] к нему выбрасывает всё, что записано после. Берётся, когда запись не идёт.
     */
    fun checkpoint(): VoiceCheckpoint = VoiceCheckpoint(allocated = allocated, keptMs = keptMs, keptClips = keptClips)

    /**
     * «✕» правки: клипы, начатые после [to], выбрасываются — платформа удаляет их файлы по
     * возвращённым индексам (идущий клип тоже среди них: его рекордер платформа гасит сама).
     * Сумма и счёт сохранённых клипов — как в снимке. Счётчик индекса НЕ откатывается: индекс
     * не переиспользуется никогда (см. KDoc класса), а выброшенные клипы без файла и так
     * выпадают при [pack].
     */
    fun rollback(to: VoiceCheckpoint): List<Int> {
        startedAt = null
        startedClip = null
        keptMs = to.keptMs
        keptClips = to.keptClips
        return (to.allocated until allocated).toList()
    }

    /**
     * Перед отправкой: перебирает ВСЕ выданные индексы `0 until nextClip` — индексы монотонны,
     * и сохранённый клип может стоять после выброшенного, так что `keptClips` здесь неверен.
     * Выброшенный клип файла не имеет — [hasFile] даёт `false`, и он выпадает. Остальные
     * получают индексы `0..n-1` подряд, ссылки отметок переписываются (см. [packVoiceClips]).
     */
    fun pack(hasFile: (Int) -> Boolean, annotations: List<Annotation>): PackedVoiceClips =
        packVoiceClips(clipCount = allocated, hasFile = hasFile, annotations = annotations)
}

/** Снимок [VoiceClipSession.checkpoint]: до него [VoiceClipSession.rollback] откатывает правку. */
class VoiceCheckpoint internal constructor(
    internal val allocated: Int,
    internal val keptMs: Long,
    internal val keptClips: Int,
)

/** Клипы для отчёта: [clips] — старые индексы в новом порядке; отметки ссылаются на новые. */
data class PackedVoiceClips(val clips: List<Int>, val annotations: List<Annotation>)

/**
 * Перед отправкой: клип без файла (рекордер не записал) выпадает, остальные получают индексы
 * `0..n-1` подряд, ссылки отметок переписываются; отметка выпавшего клипа остаётся без голоса.
 * Иначе манифест сослался бы на `voice/<i>.m4a`, которого нет в пакете. Платформа зовёт
 * [VoiceClipSession.pack] — он сам подставляет верный [clipCount].
 */
internal fun packVoiceClips(clipCount: Int, hasFile: (Int) -> Boolean, annotations: List<Annotation>): PackedVoiceClips {
    val kept = (0 until clipCount).filter(hasFile)
    val newIndex = kept.withIndex().associate { (new, old) -> old to new }
    return PackedVoiceClips(
        clips = kept,
        annotations = annotations.map { a -> a.voiceClip?.let { a.withVoiceClip(newIndex[it]) } ?: a },
    )
}
