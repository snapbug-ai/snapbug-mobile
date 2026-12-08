package io.snapbug.annotation

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The live voice meter (SNA-272), the landing's voice-note sheet in Compose: «● Recording» with
 * the timer in monospace on the right, and under it [VOICE_METER_BARS] thin rounded bars in the
 * host accent whose heights follow the real microphone ([levels], oldest → newest, 0..1 — see
 * [VoiceLevelHistory]; new bars enter on the right). Shared by the report sheet's mic and the
 * annotation editor's voice clips.
 */
@Composable
fun VoiceMeter(
    label: String,
    elapsedSeconds: Int,
    levels: List<Float>,
    accent: Color,
    textColor: Color,
    timerColor: Color,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    val pulse by rememberInfiniteTransition(label = "voice-meter").animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "voice-meter-dot",
    )
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Spacer(
                Modifier
                    .size(8.dp)
                    .alpha(pulse)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatVoiceTime(elapsedSeconds),
                color = timerColor,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(10.dp))
        VoiceBars(levels, accent, Modifier.fillMaxWidth().height(VOICE_METER_MAX_BAR_DP.dp))
    }
}

/**
 * The bars alone, spread edge to edge (`justify-between` on the landing), each centered vertically.
 * Drawn on one Canvas: 26 Boxes re-laid out ~16 times a second is needless work.
 */
@Composable
fun VoiceBars(levels: List<Float>, accent: Color, modifier: Modifier = Modifier) {
    val count = VOICE_METER_BARS
    // Fewer than 26 values (a fixture, a host's own buffer) are padded with silence on the left.
    val shown = if (levels.size >= count) levels.takeLast(count) else List(count - levels.size) { 0f } + levels
    Canvas(modifier) {
        val barWidth = 3.dp.toPx()
        val step = if (count > 1) (size.width - barWidth) / (count - 1) else 0f
        val radius = CornerRadius(barWidth / 2f)
        shown.forEachIndexed { i, level ->
            val h = voiceBarHeightDp(level).dp.toPx().coerceAtMost(size.height)
            drawRoundRect(
                color = accent,
                topLeft = Offset(i * step, (size.height - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = radius,
            )
        }
    }
}
