package io.snapbug.recorder.cta

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import io.snapbug.recorder.designsystem.RecorderButton
import io.snapbug.recorder.designsystem.RecorderCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.snapbug.recorder.desktop.DesktopSetupDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.cta_desktop_button
import recorderapp.composeapp.generated.resources.cta_desktop_feature_fix
import recorderapp.composeapp.generated.resources.cta_desktop_feature_qa
import recorderapp.composeapp.generated.resources.cta_desktop_feature_str
import recorderapp.composeapp.generated.resources.cta_desktop_subtitle
import recorderapp.composeapp.generated.resources.cta_desktop_title

@Composable
fun CtaBanner(modifier: Modifier = Modifier) {
    var showSetup by remember { mutableStateOf(false) }

    RecorderCard(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.cta_desktop_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(Res.string.cta_desktop_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))

        // Vector icons, not emoji: Skia on iOS renders emoji as tofu.
        FeatureRow(Icons.Outlined.FormatListNumbered, stringResource(Res.string.cta_desktop_feature_str))
        Spacer(Modifier.height(6.dp))
        FeatureRow(Icons.Outlined.Checklist, stringResource(Res.string.cta_desktop_feature_qa))
        Spacer(Modifier.height(6.dp))
        FeatureRow(Icons.Outlined.Build, stringResource(Res.string.cta_desktop_feature_fix))

        Spacer(Modifier.height(16.dp))

        RecorderButton(
            text = stringResource(Res.string.cta_desktop_button),
            onClick = { showSetup = true },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (showSetup) DesktopSetupDialog(onDismiss = { showSetup = false })
}

@Composable
private fun FeatureRow(icon: ImageVector, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
