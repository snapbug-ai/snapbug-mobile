package io.snapbug.recorder.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_solution_cta
import recorderapp.composeapp.generated.resources.onboarding_solution_fix1
import recorderapp.composeapp.generated.resources.onboarding_solution_fix2
import recorderapp.composeapp.generated.resources.onboarding_solution_fix3
import recorderapp.composeapp.generated.resources.onboarding_solution_fix4
import recorderapp.composeapp.generated.resources.onboarding_solution_headline
import recorderapp.composeapp.generated.resources.onboarding_solution_pain1
import recorderapp.composeapp.generated.resources.onboarding_solution_pain2
import recorderapp.composeapp.generated.resources.onboarding_solution_pain3
import recorderapp.composeapp.generated.resources.onboarding_solution_pain4

private data class SolutionItemRes(
    val emoji: String,
    val painRes: StringResource,
    val fixRes: StringResource,
)

private val solutions = listOf(
    SolutionItemRes("\uD83D\uDCF8", Res.string.onboarding_solution_pain1, Res.string.onboarding_solution_fix1),
    SolutionItemRes("\uD83C\uDFAC", Res.string.onboarding_solution_pain2, Res.string.onboarding_solution_fix2),
    SolutionItemRes("\uD83E\uDD16", Res.string.onboarding_solution_pain3, Res.string.onboarding_solution_fix3),
    SolutionItemRes("\uD83C\uDFA8", Res.string.onboarding_solution_pain4, Res.string.onboarding_solution_fix4),
)

@Composable
fun SolutionScreen(onNext: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 5, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_solution_headline))

        Spacer(modifier = Modifier.height(24.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            for (item in solutions) {
                SolutionCard(
                    emoji = item.emoji,
                    pain = stringResource(item.painRes),
                    solution = stringResource(item.fixRes),
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OnboardingPrimaryButton(
            text = stringResource(Res.string.onboarding_solution_cta),
            onClick = onNext,
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun SolutionCard(emoji: String, pain: String, solution: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(emoji, fontSize = 22.sp)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pain,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = solution,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 22.sp,
            )
        }
    }
}
