package io.snapbug.recorder.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_processing_step1
import recorderapp.composeapp.generated.resources.onboarding_processing_step2
import recorderapp.composeapp.generated.resources.onboarding_processing_step3

@Composable
fun ProcessingScreen(onComplete: () -> Unit) {
    var visibleStep by remember { mutableIntStateOf(0) }

    val steps = listOf(
        stringResource(Res.string.onboarding_processing_step1),
        stringResource(Res.string.onboarding_processing_step2),
        stringResource(Res.string.onboarding_processing_step3),
    )

    LaunchedEffect(Unit) {
        delay(800)
        visibleStep = 1
        delay(800)
        visibleStep = 2
        delay(900)
        onComplete()
    }

    val infiniteTransition = rememberInfiniteTransition()
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse,
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "\uD83D\uDC1B",
            fontSize = 64.sp,
            modifier = Modifier.scale(pulse),
        )

        Spacer(modifier = Modifier.height(32.dp))

        for ((index, step) in steps.withIndex()) {
            AnimatedVisibility(
                visible = visibleStep >= index,
                enter = fadeIn(tween(400)),
            ) {
                Text(
                    text = step,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (index == steps.lastIndex) FontWeight.Bold else FontWeight.Normal,
                    color = if (index == steps.lastIndex) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (index < steps.lastIndex) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
