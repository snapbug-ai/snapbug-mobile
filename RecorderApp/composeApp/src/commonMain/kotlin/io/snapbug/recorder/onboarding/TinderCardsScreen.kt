package io.snapbug.recorder.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_tinder_card1
import recorderapp.composeapp.generated.resources.onboarding_tinder_card2
import recorderapp.composeapp.generated.resources.onboarding_tinder_card3
import recorderapp.composeapp.generated.resources.onboarding_tinder_card4
import recorderapp.composeapp.generated.resources.onboarding_tinder_headline
import recorderapp.composeapp.generated.resources.onboarding_tinder_no
import recorderapp.composeapp.generated.resources.onboarding_tinder_subheadline
import recorderapp.composeapp.generated.resources.onboarding_tinder_yes
import kotlin.math.abs
import kotlin.math.roundToInt

private val cardResources = listOf(
    Res.string.onboarding_tinder_card1,
    Res.string.onboarding_tinder_card2,
    Res.string.onboarding_tinder_card3,
    Res.string.onboarding_tinder_card4,
)

private const val SWIPE_THRESHOLD = 150f

@Composable
fun TinderCardsScreen(onComplete: (Set<String>) -> Unit, onBack: () -> Unit) {
    var currentIndex by remember { mutableIntStateOf(0) }
    val agreed = remember { mutableStateListOf<String>() }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var userHasSwiped by remember { mutableStateOf(false) }

    // Wiggle hint animation — plays once on first card until user swipes
    val hintOffset = remember { Animatable(0f) }
    LaunchedEffect(userHasSwiped) {
        if (!userHasSwiped) {
            kotlinx.coroutines.delay(600)
            while (!userHasSwiped) {
                hintOffset.animateTo(40f, tween(300))
                hintOffset.animateTo(-40f, tween(300))
                hintOffset.animateTo(20f, tween(200))
                hintOffset.animateTo(0f, tween(200))
                kotlinx.coroutines.delay(2000)
            }
        }
    }

    val cardTexts = cardResources.map { stringResource(it) }

    fun advance(agreedCard: Boolean) {
        if (agreedCard) agreed.add(cardTexts[currentIndex])
        offsetX = 0f
        if (currentIndex < cardResources.lastIndex) {
            currentIndex++
        } else {
            onComplete(agreed.toSet())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 6, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_tinder_headline))
        Spacer(modifier = Modifier.height(8.dp))
        OnboardingSubheadline(stringResource(Res.string.onboarding_tinder_subheadline))

        Spacer(modifier = Modifier.weight(0.3f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (currentIndex <= cardResources.lastIndex) {
                // Combine user drag offset with hint wiggle
                val totalOffset = if (offsetX != 0f || userHasSwiped) offsetX else offsetX + hintOffset.value
                val rotation by animateFloatAsState(
                    targetValue = totalOffset / 30f,
                    animationSpec = tween(50),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(220.dp)
                        .offset { IntOffset(totalOffset.roundToInt(), 0) }
                        .rotate(rotation)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .pointerInput(currentIndex) {
                            detectHorizontalDragGestures(
                                onDragStart = { userHasSwiped = true },
                                onDragEnd = {
                                    if (abs(offsetX) > SWIPE_THRESHOLD) {
                                        advance(agreedCard = offsetX > 0)
                                    } else {
                                        offsetX = 0f
                                    }
                                },
                                onDragCancel = { offsetX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    offsetX += dragAmount
                                },
                            )
                        }
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (offsetX > 50f) {
                        Text(
                            text = "\u2713",
                            fontSize = 40.sp,
                            color = Color(0xFF4CAF50),
                            modifier = Modifier.align(Alignment.TopStart),
                        )
                    } else if (offsetX < -50f) {
                        Text(
                            text = "\u2717",
                            fontSize = 40.sp,
                            color = Color(0xFFFF5722),
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    }

                    Text(
                        text = "\u00AB${cardTexts[currentIndex]}\u00BB",
                        style = MaterialTheme.typography.titleMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        lineHeight = 26.sp,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "${currentIndex + 1} / ${cardResources.size}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF5722).copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("\u2717", color = Color(0xFFFF5722), fontSize = 16.sp)
                }
                Text(
                    text = " ${stringResource(Res.string.onboarding_tinder_no)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${stringResource(Res.string.onboarding_tinder_yes)} ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF4CAF50).copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("\u2713", color = Color(0xFF4CAF50), fontSize = 16.sp)
                }
            }
        }

        Spacer(modifier = Modifier.weight(0.3f))
    }
}
