package io.snapbug.annotation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pill chip in the Recorder design language: white card with a subtle outline,
 * deep-green fill when active.
 */
@Composable
fun ToolChip(
    text: String,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (isActive) colors.activeTool else colors.surface)
            .border(1.dp, if (isActive) colors.activeTool else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (isActive) colors.onActiveTool else colors.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Ask AI ghost pill (Flow `.btn-ghost`): neutral `surfaceContainerHighest` fill,
 * label/icon tinted `primaryContainer`. One accent per screen — Send (accent) stays the
 * single primary CTA, so Ask AI is intentionally not a second colored accent.
 */
@Composable
fun AiPillButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.aiAccent)
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.onAiAccent,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/**
 * Send CTA pill (Flow `.btn-primary`): flat accent fill, `onAccent` label.
 * The single accent on the annotation screen — radius 999 (pill).
 */
@Composable
fun GradientPillButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.ctaFill)
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.onCta,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
