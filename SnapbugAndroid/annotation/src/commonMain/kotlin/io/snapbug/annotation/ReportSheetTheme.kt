package io.snapbug.annotation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.snapbug.tokens.SnapbugColors
import kotlin.math.pow

/**
 * Colors of the report sheet (SNA-272) — the sheet the shake / bubble / notification open, in the
 * full SDK and in `snapbug-lite`, on Android and iOS. Every value is ARGB `0xAARRGGBB` as a
 * [Long] (`0xFF8A74EE`), so the same type works from Kotlin, Swift and `<meta-data>`.
 *
 * - [accent] — Send, the shake switch, focus ring, the «Connect» pill; [onAccent] — text on it.
 * - [surface] / [onSurface] — the sheet and its main text; [mutedText] — placeholders, captions.
 * - [fieldBackground] — the description field; [outline] — borders, the grabber.
 * - [scrim] — the dim layer over the app behind the sheet (Android; iOS dims by itself).
 *
 * Presets: [Dark] (graphite, the default — the look before SNA-272), [Light]; [fromAccent] derives
 * a palette from one brand color. Pick which palette is shown with [ReportSheetTheme].
 */
data class ReportSheetColors(
    val accent: Long,
    val onAccent: Long,
    val surface: Long,
    val onSurface: Long,
    val mutedText: Long,
    val fieldBackground: Long,
    val outline: Long,
    val scrim: Long,
) {
    /** The sheet is dark (light text on a dark surface) — status-bar icons, red tones follow it. */
    val isDark: Boolean get() = relativeLuminance(surface) < DARK_SURFACE_LUMINANCE

    /**
     * [accent] as text or an icon on [surface] («Mark up», the «Connect» pill): the accent itself
     * when it reads (≥ 4.5:1), otherwise shifted toward [onSurface] until it does — a yellow brand
     * color stays usable on the light sheet.
     */
    val accentText: Long get() = readableOn(accent, surface)

    /** Red of the record dot, the mic while recording and the unread badge — tuned to the surface. */
    val danger: Long get() = if (isDark) DANGER_ON_DARK else DANGER_ON_LIGHT

    /** Text on [danger] (the unread badge), ≥ 4.5:1. */
    val onDanger: Long get() = contentColorFor(danger)

    /** This palette with another accent; [onAccent] is recomputed so it stays ≥ 4.5:1 on it. */
    fun withAccent(accent: Long): ReportSheetColors {
        val opaque = accent or 0xFF000000L
        return copy(accent = opaque, onAccent = contentColorFor(opaque))
    }

    companion object {
        /** Graphite PurpleFlow — the sheet as it shipped before SNA-272 (design-tokens theme `dark`). */
        val Dark: ReportSheetColors = ReportSheetColors(
            accent = SnapbugColors.accent.argb(),
            // White on the brand violet, as before (3.6:1 — the brand look; [fromAccent] is strict).
            onAccent = SnapbugColors.onAccent.argb(),
            surface = SnapbugColors.surfaceContainer.argb(),
            onSurface = SnapbugColors.onSurface.argb(),
            mutedText = SnapbugColors.textSecondary.argb(),
            fieldBackground = SnapbugColors.surfaceContainerLow.argb(),
            outline = SnapbugColors.outlineVariant.argb(),
            scrim = 0x73000000L,
        )

        /** Light sheet: white surface, near-black text, a deeper violet that reads on white. */
        val Light: ReportSheetColors = ReportSheetColors(
            accent = 0xFF6B53D6L,
            onAccent = 0xFFFFFFFFL,
            surface = 0xFFFFFFFFL,
            onSurface = 0xFF15161AL,
            mutedText = 0xFF5F616AL,
            fieldBackground = 0xFFF3F3F6L,
            outline = 0xFFE1E1E7L,
            scrim = 0x59000000L,
        )

        /**
         * A palette around one brand color: [Dark] (or [Light] with `dark = false`) with [accent],
         * and [onAccent] white or near-black — whichever gives ≥ 4.5:1 (WCAG AA).
         */
        fun fromAccent(accent: Long, dark: Boolean = true): ReportSheetColors =
            (if (dark) Dark else Light).withAccent(accent)
    }
}

/** Which palette the sheet uses: always dark, always light, or the device's dark mode. */
enum class ReportSheetMode { DARK, LIGHT, SYSTEM }

/**
 * The report sheet's color scheme, set by the host app (SNA-272):
 *
 * ```kotlin
 * Snapbug.start(this) { debugFeedback { sheetTheme = ReportSheetTheme.System } }
 * Snapbug.start(this) { debugFeedback { sheetTheme = ReportSheetTheme.fromAccent(0xFF0A84FF) } }
 * ```
 *
 * or with no code — `<meta-data android:name="ai.snapbug.SHEET_THEME" android:value="light"/>`
 * and `ai.snapbug.ACCENT` = `#RRGGBB` (Android), `SnapbugSheetTheme` / `SnapbugAccent` in
 * Info.plist (iOS). Default [Dark] — the graphite sheet. The accent also tints the buttons of the
 * annotation editor the sheet opens.
 */
data class ReportSheetTheme(
    val mode: ReportSheetMode = ReportSheetMode.DARK,
    val dark: ReportSheetColors = ReportSheetColors.Dark,
    val light: ReportSheetColors = ReportSheetColors.Light,
) {
    /** The palette to draw with, given whether the device is in dark mode now. */
    fun colors(systemInDarkMode: Boolean): ReportSheetColors = when (mode) {
        ReportSheetMode.DARK -> dark
        ReportSheetMode.LIGHT -> light
        ReportSheetMode.SYSTEM -> if (systemInDarkMode) dark else light
    }

    /** Both palettes with [accent] (ARGB, e.g. `0xFF0A84FF`). */
    fun withAccent(accent: Long): ReportSheetTheme =
        copy(dark = dark.withAccent(accent), light = light.withAccent(accent))

    companion object {
        /** Graphite — the default. */
        val Dark: ReportSheetTheme = ReportSheetTheme(ReportSheetMode.DARK)

        /** White sheet. */
        val Light: ReportSheetTheme = ReportSheetTheme(ReportSheetMode.LIGHT)

        /** Follows the device's dark mode. */
        val System: ReportSheetTheme = ReportSheetTheme(ReportSheetMode.SYSTEM)

        /** [mode] with the brand color [accent] (ARGB) in place of the violet. */
        fun fromAccent(accent: Long, mode: ReportSheetMode = ReportSheetMode.DARK): ReportSheetTheme =
            ReportSheetTheme(mode).withAccent(accent)

        /** One fixed palette, whatever the device mode. */
        fun custom(colors: ReportSheetColors): ReportSheetTheme =
            ReportSheetTheme(ReportSheetMode.DARK, dark = colors, light = colors)

        /**
         * The theme from no-code settings — Android `<meta-data>` `ai.snapbug.SHEET_THEME` /
         * `ai.snapbug.ACCENT`, iOS Info.plist `SnapbugSheetTheme` / `SnapbugAccent`. [mode]:
         * `dark` / `light` / `system` (any case). [accent]: `#RRGGBB`, `RRGGBB`, `#AARRGGBB`, or a
         * color [Number] — Android hands `android:value="#8A74EE"` to the app as an `Integer`.
         * `null` when neither is set or both are unreadable (then the caller's default applies).
         */
        fun fromSettings(mode: Any?, accent: Any?): ReportSheetTheme? {
            val parsedMode = (mode as? String)?.trim()?.lowercase()?.let { value ->
                ReportSheetMode.entries.firstOrNull { it.name.lowercase() == value }
            }
            val parsedAccent = when (accent) {
                is Number -> accent.toLong() and 0xFFFFFFFFL
                is String -> parseColor(accent)
                else -> null
            }
            if (parsedMode == null && parsedAccent == null) return null
            val base = ReportSheetTheme(parsedMode ?: ReportSheetMode.DARK)
            return if (parsedAccent == null) base else base.withAccent(parsedAccent)
        }

        /** `#RRGGBB` / `RRGGBB` / `#AARRGGBB` → ARGB; anything else → `null`. */
        fun parseColor(hex: String): Long? {
            val digits = hex.trim().removePrefix("#")
            if (digits.length != 6 && digits.length != 8) return null
            // Hex digits only: toLongOrNull would also take a sign («-12345»).
            if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            val value = digits.toLongOrNull(16) ?: return null
            return if (digits.length == 6) value or 0xFF000000L else value
        }
    }
}

/**
 * The annotation editor the sheet opens, in this theme's accent: Send / Done, the active tool and
 * the selection take the [ReportSheetTheme.dark] palette's accent, and so does the Ask AI label
 * (one accent per screen; its pill stays tonal graphite so it doesn't merge with Done). The editor
 * itself stays graphite (a screenshot reads best on dark). [ReportSheetTheme.Dark] gives exactly
 * [AnnotationColorScheme.dark].
 */
fun ReportSheetTheme.editorColors(): AnnotationColorScheme {
    val base = AnnotationColorScheme.dark()
    val accent = Color(dark.accent)
    val onAccent = Color(dark.onAccent)
    return base.copy(
        accent = accent,
        activeTool = accent,
        onActiveTool = onAccent,
        ctaFill = accent,
        onCta = onAccent,
        onAiAccent = if (accent == base.accent) base.onAiAccent else accent,
    )
}

/** WCAG relative luminance of an ARGB color (alpha ignored), 0 (black) … 1 (white). */
fun relativeLuminance(argb: Long): Double {
    fun channel(shift: Int): Double {
        val c = ((argb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/** WCAG contrast ratio of two ARGB colors, 1 … 21. */
fun contrastRatio(first: Long, second: Long): Double {
    val a = relativeLuminance(first)
    val b = relativeLuminance(second)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

/**
 * Text color for [background]: the graphite near-black when it reaches 4.5:1, else white when it
 * does, else whichever of white / black contrasts more — one of the two always clears 4.5:1.
 */
fun contentColorFor(background: Long): Long = when {
    contrastRatio(INK, background) >= MIN_TEXT_CONTRAST &&
        contrastRatio(INK, background) >= contrastRatio(WHITE, background) -> INK
    contrastRatio(WHITE, background) >= MIN_TEXT_CONTRAST -> WHITE
    contrastRatio(BLACK, background) >= contrastRatio(WHITE, background) -> BLACK
    else -> WHITE
}

/** [color] moved toward black or white (away from [background]) until it reaches 4.5:1 on it. */
internal fun readableOn(color: Long, background: Long, minRatio: Double = MIN_TEXT_CONTRAST): Long {
    if (contrastRatio(color, background) >= minRatio) return color
    val target = if (relativeLuminance(background) < 0.5) WHITE else BLACK
    var step = 1
    while (step <= 20) {
        val mixed = mix(color, target, step / 20.0)
        if (contrastRatio(mixed, background) >= minRatio) return mixed
        step++
    }
    return target
}

private fun mix(from: Long, to: Long, t: Double): Long {
    fun channel(shift: Int): Long {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return (a + (b - a) * t).toLong().coerceIn(0, 255)
    }
    return 0xFF000000L or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private fun Color.argb(): Long = toArgb().toLong() and 0xFFFFFFFFL

private const val MIN_TEXT_CONTRAST = 4.5
private const val DARK_SURFACE_LUMINANCE = 0.18
private const val INK = 0xFF0A0B0DL
private const val WHITE = 0xFFFFFFFFL
private const val BLACK = 0xFF000000L
private const val DANGER_ON_DARK = 0xFFDF7E8DL
private const val DANGER_ON_LIGHT = 0xFFC2364DL
