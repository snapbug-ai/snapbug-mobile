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
import recorderapp.composeapp.generated.resources.onboarding_goal_bugs
import recorderapp.composeapp.generated.resources.onboarding_goal_fix
import recorderapp.composeapp.generated.resources.onboarding_goal_headline
import recorderapp.composeapp.generated.resources.onboarding_goal_speed
import recorderapp.composeapp.generated.resources.onboarding_goal_track
import recorderapp.composeapp.generated.resources.onboarding_goal_understand
import recorderapp.composeapp.generated.resources.onboarding_goal_visual

private data class GoalOption(val emoji: String, val labelRes: StringResource)

private val goals = listOf(
    GoalOption("\uD83D\uDC1B", Res.string.onboarding_goal_bugs),
    GoalOption("\uD83D\uDCF8", Res.string.onboarding_goal_visual),
    GoalOption("\uD83E\uDD16", Res.string.onboarding_goal_fix),
    GoalOption("\uD83D\uDD04", Res.string.onboarding_goal_speed),
    GoalOption("\u2753", Res.string.onboarding_goal_understand),
    GoalOption("\uD83D\uDCCA", Res.string.onboarding_goal_track),
)

@Composable
fun GoalScreen(onNext: (Set<String>) -> Unit, onBack: () -> Unit) {
    val selectedIndices = remember { mutableStateListOf<Int>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 2, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_goal_headline))

        Spacer(modifier = Modifier.height(24.dp))

        val resolvedLabels = goals.map { stringResource(it.labelRes) }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            goals.forEachIndexed { index, goal ->
                MultiSelectOption(
                    emoji = goal.emoji,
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
            enabled = selectedIndices.isNotEmpty(),
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}
