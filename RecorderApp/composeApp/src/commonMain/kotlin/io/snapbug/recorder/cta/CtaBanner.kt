package io.snapbug.recorder.cta

import androidx.compose.foundation.background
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
import io.snapbug.recorder.designsystem.MeshGradientButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.cta_desktop_button
import recorderapp.composeapp.generated.resources.cta_desktop_feature_fix
import recorderapp.composeapp.generated.resources.cta_desktop_feature_qa
import recorderapp.composeapp.generated.resources.cta_desktop_feature_str
import recorderapp.composeapp.generated.resources.cta_desktop_link
import recorderapp.composeapp.generated.resources.cta_desktop_subtitle
import recorderapp.composeapp.generated.resources.cta_desktop_title

@Composable
fun CtaBanner(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val downloadUrl = "https://${stringResource(Res.string.cta_desktop_link)}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.cta_desktop_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(Res.string.cta_desktop_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))

        // Векторные иконки, а не emoji: Skia на iOS рисует emoji «тофу».
        FeatureRow(Icons.Outlined.FormatListNumbered, stringResource(Res.string.cta_desktop_feature_str))
        Spacer(Modifier.height(6.dp))
        FeatureRow(Icons.Outlined.Checklist, stringResource(Res.string.cta_desktop_feature_qa))
        Spacer(Modifier.height(6.dp))
        FeatureRow(Icons.Outlined.Build, stringResource(Res.string.cta_desktop_feature_fix))

        Spacer(Modifier.height(16.dp))

        MeshGradientButton(
            text = stringResource(Res.string.cta_desktop_button),
            onClick = { uriHandler.openUri(downloadUrl) },
            modifier = Modifier.fillMaxWidth(),
            fontSize = 14.sp,
            horizontalPadding = 32.dp,
            verticalPadding = 12.dp,
        )
    }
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
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
