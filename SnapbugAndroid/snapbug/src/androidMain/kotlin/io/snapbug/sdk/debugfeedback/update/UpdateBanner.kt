package io.snapbug.sdk.debugfeedback.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors

@Composable
internal fun UpdateBanner(
    currentVersion: String,
    latestVersion: String,
    changelog: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(true) }
    val uriHandler = LocalUriHandler.current

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically() + fadeIn(),
        exit = slideOutVertically() + fadeOut(),
    ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SnapbugSdkRadii.small))
                .background(SnapbugColors.accent.copy(alpha = 0.15f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = Strings.updateAvailable(latestVersion),
                    color = SnapbugColors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (changelog.isNotBlank()) {
                    Text(
                        text = changelog,
                        color = SnapbugColors.onSurface.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            SnapbugPrimaryButton(
                onClick = {
                    uriHandler.openUri("https://central.sonatype.com/artifact/ai.snapbug/snapbug")
                },
            ) {
                Text(
                    text = Strings.update,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = {
                    visible = false
                    onDismiss()
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = Strings.a11yDismiss,
                    tint = SnapbugColors.onSurface.copy(alpha = 0.5f),
                )
            }
        }
    }
}
