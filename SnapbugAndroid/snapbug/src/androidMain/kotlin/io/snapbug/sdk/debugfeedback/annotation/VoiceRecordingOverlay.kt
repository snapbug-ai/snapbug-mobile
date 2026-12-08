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
 * Плашка идущего клипа поверх скриншота: живой график записи (SNA-272, как на лендинге — «● Запись»,
 * таймер справа, 26 столбиков громкости микрофона в акценте хоста), адресат, «Следующая отметка» и
 * «Стоп». Под ней скриншот остаётся живым — рисовать можно, не останавливая запись.
 */
@Composable
internal fun VoiceRecordingOverlay(
    elapsedSeconds: Int,
    /** Уровни громкости 0..1 от старого к свежему ([io.snapbug.annotation.VoiceLevelHistory]). */
    levels: List<Float>,
    /** «→ отметка N», с ✓ — отметка в клипе уже нарисована. */
    targetLabel: String,
    /** Растёт на каждую попытку второй отметки в клипе — кнопка «Следующая отметка» мигает. */
    nextPulse: Int,
    onNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    /** Акцент темы шторки хоста — столбики графика. */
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
