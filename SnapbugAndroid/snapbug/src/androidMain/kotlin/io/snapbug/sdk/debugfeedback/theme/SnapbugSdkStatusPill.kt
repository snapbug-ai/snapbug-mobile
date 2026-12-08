package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PillHeight = 26.dp
private val DotSize = 6.dp
private val HorizontalPillPadding = 11.dp
private val PillContentGap = 7.dp

/**
 * Flow status pill (`.pill`): height 26dp, pill shape, `surfaceContainerHigh`
 * background, `textSecondary` label, optional 6dp colored status dot (`.pill-dot`).
 * Graphite principle: one accent per screen — status is a small signal (dot + text),
 * never a solid colored fill.
 */
@Composable
fun SnapbugSdkStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    Row(
        modifier = modifier
            .height(PillHeight)
            .clip(SnapbugSdkPillShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = HorizontalPillPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PillContentGap),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(DotSize)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
