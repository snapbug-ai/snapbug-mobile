package io.snapbug.recorder.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_continue
import recorderapp.composeapp.generated.resources.onboarding_pain_describe
import recorderapp.composeapp.generated.resources.onboarding_pain_headline
import recorderapp.composeapp.generated.resources.onboarding_pain_lost
import recorderapp.composeapp.generated.resources.onboarding_pain_subheadline
import recorderapp.composeapp.generated.resources.onboarding_pain_tools
import recorderapp.composeapp.generated.resources.onboarding_pain_unclear
import recorderapp.composeapp.generated.resources.onboarding_pain_wait

private data class PainOption(val emoji: String, val labelRes: StringResource)

private val painPoints = listOf(
    PainOption("\uD83D\uDE24", Res.string.onboarding_pain_describe),
    PainOption("\u23F3", Res.string.onboarding_pain_wait),
    PainOption("\uD83D\uDCDD", Res.string.onboarding_pain_tools),
    PainOption("\uD83E\uDD37", Res.string.onboarding_pain_unclear),
    PainOption("\uD83D\uDCAC", Res.string.onboarding_pain_lost),
)

@Composable
fun PainPointsScreen(onNext: (Set<String>) -> Unit, onBack: () -> Unit) {
    val selectedIndices = remember { mutableStateListOf<Int>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 3, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_pain_headline))
        Spacer(modifier = Modifier.height(8.dp))
        OnboardingSubheadline(stringResource(Res.string.onboarding_pain_subheadline))

        Spacer(modifier = Modifier.height(24.dp))

        // Resolve all labels upfront for the callback
        val resolvedLabels = painPoints.map { stringResource(it.labelRes) }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            painPoints.forEachIndexed { index, pain ->
                MultiSelectOption(
                    emoji = pain.emoji,
                    label = resolvedLabels[index],
                    isSelected = index in selectedIndices,
                    onClick = {
                        if (index in selectedIndices) selectedIndices.remove(index) else selectedIndices.add(index)
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OnboardingPrimaryButton(
            text = stringResource(Res.string.onboarding_continue),
            onClick = { onNext(selectedIndices.map { resolvedLabels[it] }.toSet()) },
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}
