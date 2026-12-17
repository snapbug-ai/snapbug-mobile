package io.snapbug.recorder.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.snapbug.recorder.theme.RecorderColors
import io.snapbug.recorder.theme.recorderMonoFamily

object RecorderRadii {
    val xs = 6.dp
    val sm = 9.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 22.dp
}

enum class StatusTone { Ok, Wait, Error, Neutral }

private fun StatusTone.dot(): Color = when (this) {
    StatusTone.Ok -> RecorderColors.statusConnected
    StatusTone.Wait -> RecorderColors.statusReconnecting
    StatusTone.Error -> RecorderColors.statusDisconnected
    StatusTone.Neutral -> RecorderColors.textTertiary
}

enum class RecorderButtonStyle { Primary, Secondary, Text }

@Composable
fun RecorderButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: RecorderButtonStyle = RecorderButtonStyle.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(RecorderRadii.lg)
    val (bg, fg, border) = when (style) {
        RecorderButtonStyle.Primary -> Triple(RecorderColors.accent, Color(0xFF0A0B0D), null)
        RecorderButtonStyle.Secondary -> Triple(RecorderColors.surfaceContainer, RecorderColors.onSurface, RecorderColors.outlineVariant)
        RecorderButtonStyle.Text -> Triple(Color.Transparent, RecorderColors.accent, null)
    }
    Row(
        modifier = modifier
            .heightIn(min = if (style == RecorderButtonStyle.Text) 40.dp else 52.dp)
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = fg, strokeWidth = 2.dp)
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = fg, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun RecorderCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(RecorderRadii.xl)
    Column(
        modifier = modifier
            .clip(shape)
            .background(RecorderColors.surfaceContainer)
            .border(1.dp, RecorderColors.outlineVariant, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(20.dp),
        content = content,
    )
}

@Composable
fun RecorderStatusPill(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(RecorderColors.surfaceContainerHigh)
            .border(1.dp, RecorderColors.outlineVariant, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(tone.dot(), CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = RecorderColors.onSurface)
        if (onClick != null) {
            // Without it the pill reads as a passive badge and nobody finds the connect dialog.
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = RecorderColors.textSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun RecorderTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    mono: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    enabled: Boolean = true,
    textAlign: TextAlign = TextAlign.Start,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val shape = RoundedCornerShape(RecorderRadii.md)
    val dim = if (enabled) 1f else 0.5f
    val style = textStyle.copy(
        color = RecorderColors.onSurface.copy(alpha = dim),
        fontFamily = if (mono) recorderMonoFamily() else textStyle.fontFamily,
        textAlign = textAlign,
        letterSpacing = letterSpacing,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        textStyle = style,
        cursorBrush = SolidColor(RecorderColors.accent),
        modifier = modifier
            .clip(shape)
            .background(RecorderColors.surfaceContainerLow)
            .border(1.dp, RecorderColors.outlineVariant.copy(alpha = RecorderColors.outlineVariant.alpha * dim), shape)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(placeholder, style = style.copy(color = RecorderColors.textTertiary.copy(alpha = dim)), modifier = Modifier.fillMaxWidth())
            inner()
        },
    )
}
