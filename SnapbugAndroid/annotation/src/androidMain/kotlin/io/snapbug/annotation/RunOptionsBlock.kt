package io.snapbug.annotation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The "More options" block of the report sheet: a collapsed header with a one-line summary
 * (non-default parts in the accent color) that opens how-to-fix, auto-approve and verification.
 * Pure state + callbacks from [options]; it is collapsed every time it enters composition.
 */
@Composable
fun RunOptionsBlock(
    options: ReportSheetRunOptions,
    theme: ReportSheetTheme = ReportSheetTheme(),
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val systemDark = isSystemInDarkTheme()
    val colors = remember(theme, systemDark) { SheetPalette(theme.colors(systemDark)) }
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, role = Role.Button) { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(options.title, color = colors.onSurface, fontSize = 14.sp)
                val summary = buildAnnotatedString {
                    options.summary.forEachIndexed { index, part ->
                        if (index > 0) withStyle(SpanStyle(color = colors.muted)) { append(" · ") }
                        withStyle(SpanStyle(color = if (part.accent) colors.accentText else colors.muted)) { append(part.text) }
                    }
                }
                Text(summary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Chevron(up = expanded, color = colors.muted)
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PickerRow(options.howLabel, options.howOptions, options.selectedHowLabel(), colors, enabled)
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(options.autoApproveLabel, color = colors.onSurface, fontSize = 14.sp)
                        Text(options.autoApproveHint, color = colors.muted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = options.autoApprove,
                        onCheckedChange = options.onAutoApprove,
                        enabled = enabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                            checkedBorderColor = colors.accent,
                            uncheckedThumbColor = colors.muted,
                            uncheckedTrackColor = colors.field,
                            uncheckedBorderColor = colors.outline,
                        ),
                    )
                }
                val disabledText = options.verifyDisabledText
                if (disabledText == null) {
                    PickerRow(options.verifyLabel, options.verifyOptions, options.selectedVerifyLabel(), colors, enabled)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The label never wraps; the long reason takes the rest of the width and wraps instead.
                        Text(options.verifyLabel, color = colors.muted.copy(alpha = 0.6f), fontSize = 14.sp, maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            disabledText,
                            color = colors.muted.copy(alpha = 0.6f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** Label left, the selected option right as a text button that opens a menu of [choices]. */
@Composable
private fun PickerRow(label: String, choices: List<ReportSheetChoice>, selected: String?, colors: SheetPalette, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = colors.onSurface, fontSize = 14.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(12.dp))
        // The picker takes the rest of the row, right-aligned; a long option ellipsizes instead of
        // squeezing the label.
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled && choices.isNotEmpty(), role = Role.Button) { open = true }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selected.orEmpty(),
                    color = colors.accentText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(4.dp))
                Chevron(up = false, color = colors.accentText)
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    choices.forEach { choice ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    choice.label,
                                    fontWeight = if (choice.selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                open = false
                                choice.onSelect()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron(up: Boolean, color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val top = h * 0.38f
        val bottom = h * 0.62f
        val (y1, y2) = if (up) bottom to top else top to bottom
        drawLine(color, Offset(w * 0.25f, y1), Offset(w * 0.5f, y2), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(w * 0.5f, y2), Offset(w * 0.75f, y1), stroke.width, StrokeCap.Round)
    }
}
