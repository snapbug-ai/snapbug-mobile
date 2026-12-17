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

/** Recording result on "Send": clip files in order and the marks referencing them. */
internal data class FinishedVoice(val clipPaths: List<String>, val annotations: List<Annotation>)

/**
 * Voice recording on the iOS annotation screen, split into clips ([VoiceClipSession]): the
 * screen opens with a clip already running ([startAuto]); "Next mark" closes the clip and starts
 * a new one right away; "Stop" closes the clip; 🎤 after "Stop" starts a new clip. Each clip is its own file with at most one arrow/frame:
 * [claim] rejects a second one in the same clip, and the "Next mark" button blinks.
 */
internal class AnnotationVoice : NSObject() {

    private val recorder = IosAudioRecorder()
    private val session = VoiceClipSession(
        // Monotonic clock: a system time change won't distort the clip length or the 5-minute limit.
        now = { (NSProcessInfo.processInfo.systemUptime * 1000).toLong() },
        maxTotalMs = ANNOTATION_VOICE_MAX_SECONDS * 1000L,
        minMarklessClipMs = ANNOTATION_VOICE_MIN_MARKLESS_CLIP_MS,
        maxClips = PackagePaths.MAX_VOICE_CLIPS,
    )
    private val clipPaths = mutableMapOf<Int, String>()
    private var ticker: NSTimer? = null

    var isRecording = false
        private set

    var onRecordingChanged: ((Boolean) -> Unit)? = null

    /** The screen's current marks; "Stop" uses them to decide whether to keep the clip. */
    var currentAnnotations: () -> List<Annotation> = { emptyList() }

    /**
     * Recording pill over the canvas ([layoutOverlay]): a live wave [VoiceMeterView] on top
     * ("● Recording 0:07" + 26 accent bars driven by mic loudness), below it the target
     * "→ mark N", "Next mark" and "■ Stop".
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

    var accent: UIColor
        get() = meter.accent
        set(value) { meter.accent = value }

    /** "→ mark N"; a ✓ means the clip's mark is already drawn. */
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
        // Localized labels can be long: shrink the font on narrow screens rather than truncate.
        titleLabel?.adjustsFontSizeToFitWidth = true
        titleLabel?.minimumScaleFactor = 0.7
        addTarget(this@AnnotationVoice, NSSelectorFromString("nextTapped"), UIControlEventTouchUpInside)
    }

    /** Seconds of voice recorded across all clips. */
    val totalSeconds: Int get() = (session.totalMs() / 1000).toInt()

    init {
        overlay.addSubview(meter)
        overlay.addSubview(targetLabel)
        overlay.addSubview(stopButton)
        overlay.addSubview(nextButton)
    }

    fun layoutOverlay(canvasFrame: CValue<CGRect>) {
        // Compact and centered: on a tablet a full-width strip looks stretched.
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

    /** Auto-start on screen open and on 🎤. Asks for mic permission; if denied, continues silently without audio. */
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

    /** Who gets the new arrow/frame; on rejection the "Next mark" button blinks. */
    fun claim(annotations: List<Annotation>): VoiceClaim =
        session.claim(annotations).also { if (it == VoiceClaim.Rejected) pulseNext() }

    /** Call after every redraw of the marks. */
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

    /** "Stop" or the limit: closes the clip; a short clip without a mark is discarded with its file. */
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

    /** "Send": closes the clip and renumbers clips with files consecutively, remapping mark references. */
    fun finish(annotations: List<Annotation>): FinishedVoice {
        stop()
        val packed = session.pack(
            // Skip empty or missing files (the recorder may not have written them).
            hasFile = { clip -> clipPaths[clip]?.let(::isNonEmptyFile) == true },
            annotations = annotations,
        )
        val used = packed.clips.toSet()
        clipPaths.filterKeys { it !in used }.values.forEach(::deleteFile)
        val paths = packed.clips.map { clipPaths.getValue(it) }
        // The files now belong to the send, so release() won't delete them.
        clipPaths.clear()
        session.reset()
        return FinishedVoice(paths, packed.annotations)
    }

    /** Snapshot taken before an edit in the editor over the sheet; [rollback] reverts to it. */
    fun checkpoint(): VoiceCheckpoint = session.checkpoint()

    /** The editor's "✕": clips from this edit (and the running one) are discarded with their files; earlier ones stay. */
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

    /** Screen closed without sending: discards all clips. */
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

/** At file level: Kotlin/Native does not allow fields in the companion of an ObjC subclass. */
internal const val OVERLAY_HEIGHT = 12.0 + VOICE_METER_HEIGHT + 10.0 + 32.0 + 12.0
private const val OVERLAY_MAX_WIDTH = 360.0
private const val NEXT_WIDTH = 132.0
private const val STOP_WIDTH = 84.0
private const val METER_INTERVAL = 0.06
private val RecordingRed = UIColor(red = 0xE5 / 255.0, green = 0x48 / 255.0, blue = 0x4D / 255.0, alpha = 1.0)

private fun androidx.compose.ui.graphics.Color.ui(): UIColor = argbToUIColor(toArgb())
