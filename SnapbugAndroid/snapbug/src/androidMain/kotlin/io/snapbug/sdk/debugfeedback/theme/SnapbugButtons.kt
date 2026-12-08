package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Flow pill button shape (radius 999) — see `flow/.../base.css` `.btn`. */
val SnapbugSdkButtonShape = SnapbugSdkPillShape

/** Flow pill button height (`.btn { height: 38px }`). */
val SnapbugSdkButtonHeight: Dp = 38.dp

/** Pressed-state scale-down, mirrors `SnapbugDesktop`'s `SnapbugButton` (`PressedScale`). */
private const val PressedScale = 0.97f

/** Disabled-state content alpha, mirrors `SnapbugDesktop`'s `SnapbugButton` (`DisabledAlpha`). */
private const val DisabledAlpha = 0.35f

/**
 * Shared pressed-scale + disabled-alpha modifier chain for the four pill button variants.
 * Same behaviour as the (removed) inspector's `SnapbugButton`: a
 * [MutableInteractionSource] drives an animated 0.97 scale-down while pressed, and the whole
 * pill fades to 35% alpha when [enabled] is false (Material's own disabled-color dimming is
 * turned off below so the two effects don't stack).
 */
@Composable
private fun pressableButtonModifier(
    modifier: Modifier,
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) PressedScale else 1f, label = "snapbug-sdk-button-scale")
    return modifier
        .height(SnapbugSdkButtonHeight)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .alpha(if (enabled) 1f else DisabledAlpha)
}

/** Filled accent primary button (`.btn-primary`) — the single accent CTA on a screen. */
@Composable
fun SnapbugPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = pressableButtonModifier(modifier, enabled, interactionSource),
        enabled = enabled,
        shape = SnapbugSdkButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        interactionSource = interactionSource,
        content = content,
    )
}

/** Filled neutral pill (`.btn-ghost`) — `surfaceContainerHighest` fill, `onSurface` text. */
@Composable
fun SnapbugNeutralButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = pressableButtonModifier(modifier, enabled, interactionSource),
        enabled = enabled,
        shape = SnapbugSdkButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        interactionSource = interactionSource,
        content = content,
    )
}

/** Transparent quiet pill (`.btn-quiet`) — no fill, `textSecondary`-toned label. */
@Composable
fun SnapbugGhostButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        modifier = pressableButtonModifier(modifier, enabled, interactionSource),
        enabled = enabled,
        shape = SnapbugSdkButtonShape,
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        interactionSource = interactionSource,
        content = content,
    )
}

/** Danger pill (`.btn-danger`) — `error` wash background, `error` label. */
@Composable
fun SnapbugDangerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = pressableButtonModifier(modifier, enabled, interactionSource),
        enabled = enabled,
        shape = SnapbugSdkButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
            contentColor = MaterialTheme.colorScheme.error,
            disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
            disabledContentColor = MaterialTheme.colorScheme.error,
        ),
        interactionSource = interactionSource,
        content = content,
    )
}
