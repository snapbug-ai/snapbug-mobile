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
 * Живая волна идущей записи голоса — как плашка записи на лендинге (`HeroCapture.tsx`): строка
 * «● Запись ······ 0:07» (точка пульсирует, таймер моноширинный справа), под ней 26 тонких (3 pt)
 * скруглённых столбиков цвета акцента высотой 4…28 pt. В отличие от лендинга высота — от реальной
 * громкости микрофона: хозяин раз в ~60 мс зовёт [push] с уровнем 0…1, новый столбик въезжает
 * справа, старые уезжают влево. [reset] — в покой: столбики минимальные, таймер 0:00.
 *
 * Общий для редактора разметки (голос по меткам) и шторки отчёта (голосовая заметка), поэтому
 * живёт в `:annotation` iosMain. Высота содержимого — [VOICE_METER_HEIGHT].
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

    /** «Запись» — подпись рядом с точкой. */
    var title: String
        get() = titleLabel.text.orEmpty()
        set(value) { titleLabel.text = value }

    /** Запись идёт: точка пульсирует ([start] … [reset]). */
    var isRunning: Boolean = false
        private set

    /** Цвет столбиков (акцент темы/хоста). */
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

    /** Новый уровень громкости 0…1 — столбик справа; [elapsed] — «0:07». */
    fun push(level: Float, elapsed: String) {
        levels.addLast(level.coerceIn(0f, 1f))
        while (levels.size > BAR_COUNT) levels.removeFirst()
        timeLabel.text = elapsed
        layoutBars()
    }

    /** Запись началась: точка пульсирует, волна с нуля. */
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

    /** Запись остановлена: таймер и волна сбрасываются, точка не мигает. */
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

    /** 26 столбиков по ширине (justify-between), по центру полосы высотой [BAR_MAX]. */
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

/** Высота [VoiceMeterView]: строка «● Запись 0:07» + отступ + полоса столбиков. */
const val VOICE_METER_HEIGHT: Double = 18.0 + 10.0 + 28.0

private const val ROW = 18.0
private const val GAP = 10.0
private const val DOT = 8.0
private const val BAR_COUNT = 26
private const val BAR_WIDTH = 3.0
private const val BAR_MIN = 4.0
private const val BAR_MAX = 28.0
