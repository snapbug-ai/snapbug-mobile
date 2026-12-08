@file:OptIn(ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.annotation.Annotation
import io.snapbug.annotation.ClipEnd
import io.snapbug.annotation.VoiceClaim
import io.snapbug.annotation.VoiceCheckpoint
import io.snapbug.annotation.VoiceClipSession
import io.snapbug.annotation.voiceTarget
import io.snapbug.annotation.VoiceMeterView
import io.snapbug.annotation.VOICE_METER_HEIGHT
import io.snapbug.tokens.SnapbugColors
import androidx.compose.ui.graphics.toArgb
import io.snapbug.reportpackage.PackagePaths
import io.snapbug.sdk.debugfeedback.platform.IosAudioRecorder
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVAudioSessionRecordPermissionUndetermined
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSTimer
import platform.QuartzCore.CABasicAnimation
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UILabel
import platform.UIKit.UIView
import platform.darwin.NSObject

/** Итог записи при «Отправить»: файлы клипов по порядку и отметки со ссылками на них. */
internal data class FinishedVoice(val clipPaths: List<String>, val annotations: List<Annotation>)

/**
 * Голос на экране аннотации iOS — паритет с Android `AnnotationActivity`.
 *
 * Запись делится на клипы ([VoiceClipSession]): экран открывается с уже идущим клипом
 * ([startAuto]); «Следующая отметка» закрывает клип и сразу начинает новый; «Стоп» закрывает
 * клип; 🎤 после «Стоп» — новый клип. Каждый клип — свой файл и не больше одной стрелки/рамки:
 * вторую в том же клипе [claim] отклоняет, а кнопка «Следующая отметка» мигает.
 */
internal class AnnotationVoice : NSObject() {

    private val recorder = IosAudioRecorder()
    private val session = VoiceClipSession(
        // Монотонные часы: перевод системного времени не исказит длину клипа и лимит 5 минут.
        now = { (NSProcessInfo.processInfo.systemUptime * 1000).toLong() },
        maxTotalMs = ANNOTATION_VOICE_MAX_SECONDS * 1000L,
        minMarklessClipMs = ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS,
        maxClips = PackagePaths.MAX_VOICE_CLIPS,
    )
    /** Файлы сохранённых клипов по индексу клипа. */
    private val clipPaths = mutableMapOf<Int, String>()
    private var ticker: NSTimer? = null

    var isRecording = false
        private set

    /** Хозяин гасит «Отправить», пока идёт запись: сначала «Стоп», потом отправка. */
    var onRecordingChanged: ((Boolean) -> Unit)? = null

    /** Текущие отметки экрана — хозяин задаёт при создании; по ним «Стоп» решает судьбу клипа. */
    var currentAnnotations: () -> List<Annotation> = { emptyList() }

    // ── Views ───────────────────────────────────────────────────────────

    /**
     * Плашка записи поверх холста ([layoutOverlay]): сверху живая волна [VoiceMeterView]
     * («● Запись 0:07» + 26 столбиков акцента от громкости микрофона), под ней адресат
     * «→ отметка N», «Следующая отметка» и «■ Стоп».
     */
    val overlay: UIView = UIView().apply {
        backgroundColor = SnapbugColors.surfaceContainerHigh.ui().colorWithAlphaComponent(0.96)
        layer.cornerRadius = 16.0
        layer.borderWidth = 1.0
        layer.borderColor = SnapbugColors.outlineVariant.ui().CGColor
        clipsToBounds = true
        setHidden(true)
    }
    private val meter = VoiceMeterView(
        title = Strings.voiceRecording,
        accent = SnapbugColors.accent.ui(),
        textColor = SnapbugColors.onSurface.ui(),
        mutedTextColor = SnapbugColors.textSecondary.ui(),
        dotColor = RecordingRed,
    )

    /** Акцент темы/хоста — цвет столбиков волны. */
    var accent: UIColor
        get() = meter.accent
        set(value) { meter.accent = value }

    /** «→ отметка N», с ✓ — отметка в клипе уже нарисована. */
    private val targetLabel = UILabel().apply {
        textColor = SnapbugColors.onSurface.ui()
        font = UIFont.systemFontOfSize(13.0, weight = UIFontWeightSemibold)
        adjustsFontSizeToFitWidth = true
        minimumScaleFactor = 0.8
    }
    private val stopButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
        setTitle("■ ${Strings.menuStop}", forState = UIControlStateNormal)
        setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
        titleLabel?.font = UIFont.systemFontOfSize(14.0, weight = UIFontWeightBold)
        backgroundColor = RecordingRed
        layer.cornerRadius = 16.0
        addTarget(this@AnnotationVoice, NSSelectorFromString("toggleTapped"), UIControlEventTouchUpInside)
    }
    private val nextButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
        setTitle(Strings.annotationVoiceNext, forState = UIControlStateNormal)
        setTitleColor(SnapbugColors.onSurface.ui(), forState = UIControlStateNormal)
        titleLabel?.font = UIFont.systemFontOfSize(13.0, weight = UIFontWeightSemibold)
        backgroundColor = SnapbugColors.onSurface.ui().colorWithAlphaComponent(0.1)
        layer.cornerRadius = 16.0
        // «Следующая отметка» длиннее «Next mark»: на узком экране ужимаем шрифт, а не обрезаем.
        titleLabel?.adjustsFontSizeToFitWidth = true
        titleLabel?.minimumScaleFactor = 0.7
        addTarget(this@AnnotationVoice, NSSelectorFromString("nextTapped"), UIControlEventTouchUpInside)
    }

    /** Сколько секунд голоса уже записано во всех клипах — «Аудио 0:12» у микрофона редактора. */
    val totalSeconds: Int get() = (session.totalMs() / 1000).toInt()

    init {
        overlay.addSubview(meter)
        overlay.addSubview(targetLabel)
        overlay.addSubview(stopButton)
        overlay.addSubview(nextButton)
    }

    fun layoutOverlay(canvasFrame: CValue<CGRect>) {
        // Компактная плашка по центру сверху: на планшете полоса во всю ширину выглядит растянутой.
        canvasFrame.useContents {
            val w = (size.width - 24.0).coerceIn(0.0, OVERLAY_MAX_WIDTH)
            overlay.setFrame(CGRectMake(origin.x + (size.width - w) / 2.0, origin.y + 12.0, w, OVERLAY_HEIGHT))
        }
        val w = overlay.bounds.useContents { size.width }
        meter.setFrame(CGRectMake(14.0, 12.0, w - 28.0, VOICE_METER_HEIGHT))
        val rowY = 12.0 + VOICE_METER_HEIGHT + 10.0
        stopButton.setFrame(CGRectMake(w - 14.0 - STOP_WIDTH, rowY, STOP_WIDTH, 32.0))
        nextButton.setFrame(CGRectMake(w - 14.0 - STOP_WIDTH - 8.0 - NEXT_WIDTH, rowY, NEXT_WIDTH, 32.0))
        targetLabel.setFrame(CGRectMake(14.0, rowY, (w - 28.0 - STOP_WIDTH - NEXT_WIDTH - 16.0).coerceAtLeast(0.0), 32.0))
    }

    // ── Recording ───────────────────────────────────────────────────────

    /** Автостарт при открытии экрана и 🎤. Нет разрешения — спросим; отказали — молча без звука. */
    fun startAuto() {
        val audioSession = AVAudioSession.sharedInstance()
        when (audioSession.recordPermission()) {
            AVAudioSessionRecordPermissionGranted -> start()
            AVAudioSessionRecordPermissionUndetermined -> audioSession.requestRecordPermission { granted ->
                if (granted) NSOperationQueue.mainQueue.addOperationWithBlock { start() }
            }
            else -> Unit
        }
    }

    /** Кому достанется новая стрелка/рамка; отказ — кнопка «Следующая отметка» мигает. */
    fun claim(annotations: List<Annotation>): VoiceClaim =
        session.claim(annotations).also { if (it == VoiceClaim.Rejected) pulseNext() }

    /** Адресат на плашке — хозяин зовёт после каждой перерисовки отметок. */
    fun updateTarget(annotations: List<Annotation>) {
        targetLabel.text = voiceTarget(annotations, session.currentClip)
            ?.let { Strings.annotationVoiceTarget(it.number, it.claimed) }
            .orEmpty()
    }

    private fun start() {
        if (isRecording || !session.canStart()) return
        if (!recorder.start()) return
        session.start()
        isRecording = true
        overlay.setHidden(false)
        meter.start()
        // ~16 Гц: волна едет плавно, а не рывками.
        ticker = NSTimer.scheduledTimerWithTimeInterval(METER_INTERVAL, repeats = true) { _ -> tick() }
        tick()
        updateTarget(currentAnnotations())
        onRecordingChanged?.invoke(true)
    }

    private fun tick() {
        if (!isRecording) return
        meter.push(recorder.level(), formatRecordingTime((session.clipElapsedMs() / 1000).toInt()))
        if (session.limitReached()) stop()
    }

    /** «Стоп» и лимит: клип закрыт; короткий клип без отметки выбрасывается вместе с файлом. */
    fun stop() {
        if (!isRecording) return
        ticker?.invalidate()
        ticker = null
        isRecording = false
        val path = recorder.stop()
        when (val end = session.stop(currentAnnotations())) {
            is ClipEnd.Kept -> path?.let { clipPaths[end.clip] = it }
            is ClipEnd.Discarded, null -> path?.let(::deleteFile)
        }
        meter.reset()
        overlay.setHidden(true)
        onRecordingChanged?.invoke(false)
    }

    /** «Отправить»: закрыть клип, клипы с файлами — подряд, ссылки отметок — на новые индексы. */
    fun finish(annotations: List<Annotation>): FinishedVoice {
        stop()
        val packed = session.pack(
            // Пустой или пропавший файл (рекордер не успел записать) в пакет не идёт.
            hasFile = { clip -> clipPaths[clip]?.let(::isNonEmptyFile) == true },
            annotations = annotations,
        )
        val used = packed.clips.toSet()
        clipPaths.filterKeys { it !in used }.values.forEach(::deleteFile)
        val paths = packed.clips.map { clipPaths.getValue(it) }
        // Файлы теперь принадлежат отправке: release() после отправки их не тронет.
        clipPaths.clear()
        session.reset()
        return FinishedVoice(paths, packed.annotations)
    }

    /** Снимок перед правкой в редакторе поверх шторки — к нему откатывает [rollback]. */
    fun checkpoint(): VoiceCheckpoint = session.checkpoint()

    /** «✕» редактора: клипы этой правки (и идущий) выбрасываются вместе с файлами, прежние остаются. */
    fun rollback(to: VoiceCheckpoint) {
        ticker?.invalidate()
        ticker = null
        if (isRecording) {
            recorder.cancel()
            isRecording = false
            meter.reset()
            overlay.setHidden(true)
        }
        session.rollback(to).forEach { clip -> clipPaths.remove(clip)?.let(::deleteFile) }
        onRecordingChanged?.invoke(false)
    }

    /** Экран закрыт без отправки: все клипы выбрасываются. */
    fun release() {
        ticker?.invalidate()
        ticker = null
        if (isRecording) {
            recorder.cancel()
            isRecording = false
        }
        clipPaths.values.forEach(::deleteFile)
        clipPaths.clear()
        session.reset()
        onRecordingChanged?.invoke(false)
    }

    private fun deleteFile(path: String) {
        NSFileManager.defaultManager.removeItemAtPath(path, null)
    }

    private fun isNonEmptyFile(path: String): Boolean {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return false
        return ((attrs[NSFileSize] as? NSNumber)?.longLongValue ?: 0L) > 0L
    }

    @ObjCAction
    fun toggleTapped() {
        if (isRecording) stop() else startAuto()
    }

    @ObjCAction
    fun nextTapped() {
        if (!isRecording) return
        stop()
        start()
    }

    // ── Rendering ───────────────────────────────────────────────────────

    private fun pulseNext() {
        val bump = CABasicAnimation.animationWithKeyPath("transform.scale").apply {
            setFromValue(1.0)
            setToValue(1.15)
            duration = 0.12
            autoreverses = true
            repeatCount = 2f
        }
        nextButton.layer.addAnimation(bump, forKey = "next-pulse")
    }
}

/** На уровне файла: Kotlin/Native не даёт полей в companion у ObjC-подкласса. */
internal const val OVERLAY_HEIGHT = 12.0 + VOICE_METER_HEIGHT + 10.0 + 32.0 + 12.0
private const val OVERLAY_MAX_WIDTH = 360.0
private const val NEXT_WIDTH = 132.0
private const val STOP_WIDTH = 84.0
private const val METER_INTERVAL = 0.06
private val RecordingRed = UIColor(red = 0xE5 / 255.0, green = 0x48 / 255.0, blue = 0x4D / 255.0, alpha = 1.0)

private fun androidx.compose.ui.graphics.Color.ui(): UIColor = argbToUIColor(toArgb())
