package io.snapbug.recorder.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.mesh_button_done
import recorderapp.composeapp.generated.resources.mesh_button_error

/**
 * Button state for MeshGradientButton.
 */
enum class MeshButtonState {
    IDLE,
    LOADING,
    ERROR,
    SUCCESS,
}

// Brand-aligned colors (product-light green — design-tokens spring-green scale).
// Val names kept as Amber* to limit churn; values are the green mesh stops.
private val AmberBright = Color(0xFF6EE7A0)   // light green — top highlight
private val AmberVivid = Color(0xFF22C55E)    // brand green (green.700)
private val AmberCore = Color(0xFF16A34A)     // mid green
private val AmberDeep = Color(0xFF006E2F)     // deep green (green.900) — bottom
private val AmberDark = Color(0xFF005321)     // deepest green (green.950)
private val ErrorRed = Color(0xFFEF4444)
private val TextWhite = Color(0xFFFFFFFF)

@Composable
fun MeshGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    state: MeshButtonState = MeshButtonState.IDLE,
    enabled: Boolean = true,
    fontSize: TextUnit = 18.sp,
    horizontalPadding: Dp = 48.dp,
    verticalPadding: Dp = 20.dp,
) {
    val animatable = remember { Animatable(.1f) }
    LaunchedEffect(state) {
        when (state) {
            MeshButtonState.LOADING -> {
                while (true) {
                    animatable.animateTo(.4f, animationSpec = tween(500))
                    animatable.animateTo(.94f, animationSpec = tween(500))
                }
            }
            MeshButtonState.ERROR -> {
                animatable.animateTo(-.9f, animationSpec = tween(durationMillis = 900))
            }
            else -> {
                animatable.animateTo(.5f, animationSpec = tween(durationMillis = 900))
            }
        }
    }

    val bottomColor = remember { androidx.compose.animation.Animatable(AmberDeep) }
    LaunchedEffect(state) {
        when (state) {
            MeshButtonState.LOADING -> {
                while (true) {
                    bottomColor.animateTo(AmberCore, animationSpec = tween(durationMillis = 500))
                    bottomColor.animateTo(AmberDark, animationSpec = tween(durationMillis = 500))
                }
            }
            MeshButtonState.ERROR -> {
                bottomColor.animateTo(ErrorRed, animationSpec = tween(durationMillis = 900))
            }
            MeshButtonState.SUCCESS -> {
                bottomColor.animateTo(AmberVivid, animationSpec = tween(durationMillis = 500))
            }
            else -> {
                bottomColor.animateTo(AmberDeep, animationSpec = tween(durationMillis = 900))
            }
        }
    }

    Box(
        modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled && state != MeshButtonState.LOADING,
            ) { onClick() }
            .meshGradient(
                points = listOf(
                    listOf(
                        Offset(0f, 0f) to AmberBright,
                        Offset(.5f, 0f) to AmberVivid,
                        Offset(1f, 0f) to AmberBright,
                    ),
                    listOf(
                        Offset(0f, .5f) to AmberCore,
                        Offset(.5f, animatable.value) to AmberCore,
                        Offset(1f, .5f) to AmberCore,
                    ),
                    listOf(
                        Offset(0f, 1f) to bottomColor.value,
                        Offset(.5f, 1f) to bottomColor.value,
                        Offset(1f, 1f) to bottomColor.value,
                    ),
                ),
                resolutionX = 64,
            )
            .animateContentSize(
                animationSpec = spring(
                    stiffness = Spring.StiffnessMediumLow,
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                ),
            ),
    ) {
        AnimatedContent(
            targetState = state,
            modifier = Modifier
                .padding(horizontal = horizontalPadding, vertical = verticalPadding)
                .defaultMinSize(minHeight = 24.dp)
                .align(Alignment.Center),
            transitionSpec = {
                slideInVertically(initialOffsetY = { -it }) + fadeIn() togetherWith
                    slideOutVertically(targetOffsetY = { it }) + fadeOut() using
                    SizeTransform(
                        clip = false,
                        sizeAnimationSpec = { _, _ -> spring(stiffness = Spring.StiffnessHigh) },
                    )
            },
            contentAlignment = Alignment.Center,
        ) { currentState ->
            when (currentState) {
                MeshButtonState.LOADING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = TextWhite,
                        strokeWidth = 3.dp,
                        strokeCap = StrokeCap.Round,
                    )
                }
                MeshButtonState.ERROR -> {
                    Text(
                        text = stringResource(Res.string.mesh_button_error),
                        color = TextWhite,
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                MeshButtonState.SUCCESS -> {
                    Text(
                        text = stringResource(Res.string.mesh_button_done),
                        color = TextWhite,
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                MeshButtonState.IDLE -> {
                    Text(
                        text = text,
                        color = TextWhite,
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
