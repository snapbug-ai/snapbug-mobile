package io.snapbug.annotation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-bleed one-time coaching overlay shown the first time a user opens the
 * annotation screen. A touch indicator drags across the screenshot while an
 * arrow is progressively drawn behind it, teaching the core gesture.
 *
 * Skia-safe: only vector Canvas drawing + text, no emoji.
 *
 * @param colors active [AnnotationColorScheme] (dark SDK graphite, or light Recorder/iOS)
 *   — must match whatever [AnnotationScreen] is rendering underneath.
 * @param onDismiss called when the user taps anywhere to dismiss the hint.
 */
@Composable
internal fun FirstTimeArrowHintOverlay(
    strings: AnnotationScreenStrings,
    colors: AnnotationColorScheme,
    onDismiss: () -> Unit,
) {
    val hintArrowColor = colors.accent
    val transition = rememberInfiniteTransition(label = "arrow-hint")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "arrow-hint-progress",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = 0.55f))
            // Block interaction with the canvas underneath and dismiss on tap.
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Diagonal ↗ path (lower-left → upper-right), matching the arrow tool.
            val start = Offset(w * 0.30f, h * 0.66f)
            val end = Offset(w * 0.70f, h * 0.34f)

            // Timeline: appear → draw → arrowhead → hold → fade, then loop.
            val appear = (t / 0.12f).coerceIn(0f, 1f)
            val draw = ((t - 0.12f) / 0.58f).coerceIn(0f, 1f)
            val headP = ((t - 0.66f) / 0.10f).coerceIn(0f, 1f)
            val fadeOut = 1f - ((t - 0.90f) / 0.10f).coerceIn(0f, 1f)
            val alpha = appear * fadeOut
            if (alpha <= 0f) return@Canvas

            val tip = lerp(start, end, draw)
            val stroke = 10.dp.toPx()

            // Progressively-drawn arrow shaft.
            drawLine(
                color = hintArrowColor.copy(alpha = alpha),
                start = start,
                end = tip,
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )

            // Arrowhead appears as the tip reaches the end.
            if (headP > 0f) {
                val angle = atan2(end.y - start.y, end.x - start.x)
                val headLen = 34.dp.toPx() * headP
                val spread = 0.5f
                val h1 = Offset(
                    end.x - headLen * cos(angle - spread),
                    end.y - headLen * sin(angle - spread),
                )
                val h2 = Offset(
                    end.x - headLen * cos(angle + spread),
                    end.y - headLen * sin(angle + spread),
                )
                drawLine(hintArrowColor.copy(alpha = alpha), end, h1, stroke, cap = StrokeCap.Round)
                drawLine(hintArrowColor.copy(alpha = alpha), end, h2, stroke, cap = StrokeCap.Round)
            }

            // Fingertip touch indicator dragging along the shaft.
            drawCircle(color = Color.White.copy(alpha = 0.22f * alpha), radius = 34.dp.toPx(), center = tip)
            drawCircle(color = Color.White.copy(alpha = 0.92f * alpha), radius = 18.dp.toPx(), center = tip)
            drawCircle(
                color = hintArrowColor.copy(alpha = alpha),
                radius = 18.dp.toPx(),
                center = tip,
                style = Stroke(width = 3.dp.toPx()),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .systemBarsPadding()
                .padding(horizontal = 32.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = strings.hintTitle,
                color = colors.onSurface,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = strings.hintSubtitle,
                color = colors.onSurface.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = strings.hintDismiss,
                color = colors.onSurface.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}
