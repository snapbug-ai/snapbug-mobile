package io.snapbug.sdk.debugfeedback.annotation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.annotation.VoiceMeter
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors

/**
 * Chip of the running clip over the screenshot: a live recording graph (SNA-272, as on the landing — "● Recording",
 * timer on the right, 26 mic volume bars in the host accent), the target, "Next mark" and
 * "Stop". The screenshot underneath stays live — you can draw without stopping the recording.
 */
@Composable
internal fun VoiceRecordingOverlay(
    elapsedSeconds: Int,
    /** Volume levels 0..1 from oldest to newest ([io.snapbug.annotation.VoiceLevelHistory]). */
    levels: List<Float>,
    /** "→ mark N", with ✓ — the mark in the clip is already drawn. */
    targetLabel: String,
    /** Grows on every attempt at a second mark within a clip — the "Next mark" button blinks. */
    nextPulse: Int,
    onNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    /** Accent of the host sheet theme — the graph bars. */
    accent: Color = SnapbugColors.accent,
) {
    val nextScale = remember { Animatable(1f) }
    LaunchedEffect(nextPulse) {
        if (nextPulse == 0) return@LaunchedEffect
        repeat(2) {
            nextScale.animateTo(1.15f, tween(120))
            nextScale.animateTo(1f, tween(120))
        }
    }
    Column(
        modifier = modifier
            .padding(12.dp)
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(SnapbugSdkRadii.large))
            .background(SnapbugColors.surface.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VoiceMeter(
            label = Strings.voiceRecording,
            elapsedSeconds = elapsedSeconds,
            levels = levels,
            accent = accent,
            textColor = SnapbugColors.onSurface,
            timerColor = SnapbugColors.textSecondary,
            dotColor = RecordingRed,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = targetLabel,
                color = SnapbugColors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = nextScale.value
                        scaleY = nextScale.value
                    }
                    .clip(RoundedCornerShape(50))
                    .background(SnapbugColors.onSurface.copy(alpha = 0.14f))
                    .clickable(onClick = onNext)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(text = Strings.annotationVoiceNext, color = SnapbugColors.onSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(RecordingRed)
                    .clickable(onClick = onStop)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(text = "■ ${Strings.menuStop}", color = SnapbugColors.onError, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        Text(text = Strings.annotationVoiceHint, color = SnapbugColors.textSecondary, fontSize = 12.sp)
    }
}

private val RecordingRed = SnapbugColors.error
