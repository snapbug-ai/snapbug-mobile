package io.snapbug.sdk.debugfeedback.sheet

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.R
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import kotlin.math.roundToInt

/**
 * The shake chooser: a compact sheet over the app with Screenshot / Video / Issues
 * ([shakeChoices]). Same look and dismissal as the report sheet — tap on the dim area, swipe down
 * or Back call [onDismiss] after the slide-out; a choice calls [onChoice] right away.
 */
@Composable
internal fun ShakeChooserSheet(
    onChoice: (ShakeChoice) -> Unit,
    onDismiss: () -> Unit,
    theme: ReportSheetTheme = ReportSheetTheme.Dark,
) {
    val systemDark = isSystemInDarkTheme()
    val c = remember(theme, systemDark) { theme.colors(systemDark) }
    val surface = Color(c.surface)
    val onSurface = Color(c.onSurface)
    val muted = Color(c.mutedText)
    val accent = Color(c.accent)
    val onAccent = Color(c.onAccent)
    val tonal = onSurface.copy(alpha = if (c.isDark) 0.07f else 0.05f)

    val sheet = remember { MutableTransitionState(false).apply { targetState = true } }
    val scrim = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun close() {
        closing = true
        sheet.targetState = false
        scrim.targetState = false
    }
    LaunchedEffect(sheet.isIdle, sheet.currentState) {
        if (closing && sheet.isIdle && !sheet.currentState) onDismiss()
    }
    BackHandler { close() }

    val dismissPx = with(LocalDensity.current) { 80.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta -> drag = (drag + delta).coerceAtLeast(0f) }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visibleState = scrim, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color(c.scrim))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
            )
        }
        AnimatedVisibility(
            visibleState = sheet,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            Column(
                modifier = Modifier
                    .offset { IntOffset(0, drag.roundToInt()) }
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = SnapbugSdkRadii.card, topEnd = SnapbugSdkRadii.card))
                    .background(surface)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStopped = {
                            if (drag > dismissPx) close() else animate(drag, 0f) { value, _ -> drag = value }
                        },
                    )
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp)).background(Color(c.outline)),
                )
                Text(
                    Strings.chooserTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = muted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    shakeChoices().forEach { choice ->
                        // One accent per screen: the screenshot is the usual path.
                        val primary = choice == ShakeChoice.SCREENSHOT
                        ChoiceTile(
                            choice = choice,
                            background = if (primary) accent else tonal,
                            content = if (primary) onAccent else onSurface,
                            iconTint = when {
                                primary -> onAccent
                                choice == ShakeChoice.VIDEO -> Color(c.danger)
                                else -> onSurface
                            },
                            enabled = !closing,
                            modifier = Modifier.weight(1f),
                            onClick = { onChoice(choice) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceTile(
    choice: ShakeChoice,
    background: Color,
    content: Color,
    iconTint: Color,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .height(88.dp)
            .clip(RoundedCornerShape(SnapbugSdkRadii.large))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(
                when (choice) {
                    ShakeChoice.SCREENSHOT -> R.drawable.snapbug_ic_camera
                    ShakeChoice.VIDEO -> R.drawable.snapbug_ic_record
                    ShakeChoice.ISSUES -> R.drawable.snapbug_ic_clipboard
                },
            ),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Text(choice.label(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = content)
    }
}
