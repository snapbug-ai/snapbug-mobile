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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_continue
import recorderapp.composeapp.generated.resources.onboarding_role_designer
import recorderapp.composeapp.generated.resources.onboarding_role_developer
import recorderapp.composeapp.generated.resources.onboarding_role_headline
import recorderapp.composeapp.generated.resources.onboarding_role_lead
import recorderapp.composeapp.generated.resources.onboarding_role_other
import recorderapp.composeapp.generated.resources.onboarding_role_pm
import recorderapp.composeapp.generated.resources.onboarding_role_qa
import recorderapp.composeapp.generated.resources.onboarding_role_subheadline

private data class RoleOption(val icon: ImageVector, val labelRes: StringResource)

private val roles = listOf(
    RoleOption(Icons.Default.Search, Res.string.onboarding_role_qa),
    RoleOption(Icons.Default.Checklist, Res.string.onboarding_role_pm),
    RoleOption(Icons.Default.Brush, Res.string.onboarding_role_designer),
    RoleOption(Icons.Default.Code, Res.string.onboarding_role_developer),
    RoleOption(Icons.Default.WorkOutline, Res.string.onboarding_role_lead),
    RoleOption(Icons.Default.MoreHoriz, Res.string.onboarding_role_other),
)

@Composable
fun RoleScreen(onNext: (String) -> Unit, onBack: () -> Unit) {
    var selectedIndex by remember { mutableStateOf(-1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 1, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_role_headline))
        Spacer(modifier = Modifier.height(8.dp))
        OnboardingSubheadline(stringResource(Res.string.onboarding_role_subheadline))

        Spacer(modifier = Modifier.height(24.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            roles.forEachIndexed { index, role ->
                val label = stringResource(role.labelRes)
                SingleSelectOption(
                    icon = role.icon,
                    label = label,
                    isSelected = selectedIndex == index,
                    onClick = { selectedIndex = index },
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val selectedLabel = if (selectedIndex >= 0) stringResource(roles[selectedIndex].labelRes) else null
        OnboardingPrimaryButton(
            text = stringResource(Res.string.onboarding_continue),
            onClick = { selectedLabel?.let(onNext) },
            enabled = selectedIndex >= 0,
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}
