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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_continue
import recorderapp.composeapp.generated.resources.onboarding_proof_headline
import recorderapp.composeapp.generated.resources.onboarding_proof_name1
import recorderapp.composeapp.generated.resources.onboarding_proof_name2
import recorderapp.composeapp.generated.resources.onboarding_proof_name3
import recorderapp.composeapp.generated.resources.onboarding_proof_role1
import recorderapp.composeapp.generated.resources.onboarding_proof_role2
import recorderapp.composeapp.generated.resources.onboarding_proof_role3
import recorderapp.composeapp.generated.resources.onboarding_proof_text1
import recorderapp.composeapp.generated.resources.onboarding_proof_text2
import recorderapp.composeapp.generated.resources.onboarding_proof_text3

private data class TestimonialRes(
    val initials: String,
    val nameRes: StringResource,
    val roleRes: StringResource,
    val textRes: StringResource,
)

private val testimonials = listOf(
    TestimonialRes("AK", Res.string.onboarding_proof_name1, Res.string.onboarding_proof_role1, Res.string.onboarding_proof_text1),
    TestimonialRes("MS", Res.string.onboarding_proof_name2, Res.string.onboarding_proof_role2, Res.string.onboarding_proof_text2),
    TestimonialRes("DP", Res.string.onboarding_proof_name3, Res.string.onboarding_proof_role3, Res.string.onboarding_proof_text3),
)

@Composable
fun SocialProofScreen(onNext: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 4, onBack = onBack)
        Spacer(modifier = Modifier.height(32.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_proof_headline))

        Spacer(modifier = Modifier.height(24.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            for (t in testimonials) {
                TestimonialCard(
                    initials = t.initials,
                    name = stringResource(t.nameRes),
                    role = stringResource(t.roleRes),
                    text = stringResource(t.textRes),
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OnboardingPrimaryButton(
            text = stringResource(Res.string.onboarding_continue),
            onClick = onNext,
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun TestimonialCard(initials: String, name: String, role: String, text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = role,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "\u00AB$text\u00BB",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 22.sp,
        )
    }
}
