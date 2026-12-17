@file:OptIn(ExperimentalForeignApi::class)

package io.snapbug.annotation

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CABasicAnimation
import platform.UIKit.NSTextAlignmentRight
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UILabel
import platform.UIKit.UIView

/**
 * Live waveform of a running voice recording: a "● Recording ······ 0:07" line (the dot pulses,
 * a monospaced timer on the right) above 26 thin (3 pt) rounded accent-colored bars, 4…28 pt
 * tall. Bar height follows the real microphone level: the host calls [push] with a 0…1 level
 * every ~60 ms, a new bar slides in from the right and older ones move left. [reset] returns
 * to idle: minimal bars, timer 0:00.
 *
 * Shared by the markup editor (per-mark voice) and the report sheet (voice note), hence it lives
 * in `:annotation` iosMain. Content height is [VOICE_METER_HEIGHT].
 */
class VoiceMeterView(
    title: String,
    accent: UIColor,
    textColor: UIColor,
    mutedTextColor: UIColor,
    dotColor: UIColor,
) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {

    private val dot = UIView().apply {
        backgroundColor = dotColor
        layer.cornerRadius = DOT / 2.0
    }
    private val titleLabel = UILabel().apply {
        text = title
        this.textColor = textColor
        font = UIFont.systemFontOfSize(13.0, weight = UIFontWeightMedium)
    }
    private val timeLabel = UILabel().apply {
        text = "0:00"
        this.textColor = mutedTextColor
        font = UIFont.monospacedDigitSystemFontOfSize(12.0, weight = UIFontWeightMedium)
        textAlignment = NSTextAlignmentRight
    }
    private val bars = List(BAR_COUNT) {
        UIView().apply {
            backgroundColor = accent
            layer.cornerRadius = BAR_WIDTH / 2.0
        }
    }
    private val levels = ArrayDeque<Float>()

    /** "Recording": the label next to the dot. */
    var title: String
        get() = titleLabel.text.orEmpty()
        set(value) { titleLabel.text = value }

    /** Recording is running: the dot pulses ([start] … [reset]). */
    var isRunning: Boolean = false
        private set

    /** Bar color (theme/host accent). */
    var accent: UIColor = accent
        set(value) {
            field = value
            bars.forEach { it.backgroundColor = value }
        }

    init {
        backgroundColor = UIColor.clearColor
        setUserInteractionEnabled(false)
        addSubview(dot)
        addSubview(titleLabel)
        addSubview(timeLabel)
        bars.forEach(::addSubview)
    }

    /** New volume level 0…1 as a bar on the right; [elapsed] is e.g. "0:07". */
    fun push(level: Float, elapsed: String) {
        levels.addLast(level.coerceIn(0f, 1f))
        while (levels.size > BAR_COUNT) levels.removeFirst()
        timeLabel.text = elapsed
        layoutBars()
    }

    /** Recording started: the dot pulses, the waveform starts from zero. */
    fun start() {
        reset()
        isRunning = true
        val pulse = CABasicAnimation.animationWithKeyPath("opacity").apply {
            setFromValue(1.0)
            setToValue(0.25)
            duration = 0.5
            autoreverses = true
            repeatCount = Float.MAX_VALUE
        }
        dot.layer.addAnimation(pulse, forKey = "rec-pulse")
    }

    /** Recording stopped: timer and waveform reset, the dot stops blinking. */
    fun reset() {
        isRunning = false
        dot.layer.removeAllAnimations()
        levels.clear()
        timeLabel.text = "0:00"
        layoutBars()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val w = bounds.useContents { size.width }
        dot.setFrame(CGRectMake(0.0, (ROW - DOT) / 2.0, DOT, DOT))
        timeLabel.setFrame(CGRectMake(w - 56.0, 0.0, 56.0, ROW))
        titleLabel.setFrame(CGRectMake(DOT + 6.0, 0.0, (w - DOT - 6.0 - 60.0).coerceAtLeast(0.0), ROW))
        layoutBars()
    }

    /** 26 bars across the width (justify-between), centered in a band [BAR_MAX] tall. */
    private fun layoutBars() {
        val w = bounds.useContents { size.width }
        if (w <= 0.0) return
        val padded = List(BAR_COUNT - levels.size) { 0f } + levels
        val step = (w - BAR_WIDTH) / (BAR_COUNT - 1)
        val centerY = ROW + GAP + BAR_MAX / 2.0
        bars.forEachIndexed { i, bar ->
            val h = BAR_MIN + (BAR_MAX - BAR_MIN) * padded[i]
            bar.setFrame(CGRectMake(i * step, centerY - h / 2.0, BAR_WIDTH, h))
        }
    }
}

/** Height of [VoiceMeterView]: the "● Recording 0:07" line + spacing + the bar band. */
const val VOICE_METER_HEIGHT: Double = 18.0 + 10.0 + 28.0

private const val ROW = 18.0
private const val GAP = 10.0
private const val DOT = 8.0
private const val BAR_COUNT = 26
private const val BAR_WIDTH = 3.0
private const val BAR_MIN = 4.0
private const val BAR_MAX = 28.0
