package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.debugfeedback.install.FixApkState
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.plugins.debugfeedback.InstallRun
import io.snapbug.tokens.SnapbugColors

/**
 * "Fix ready" at the top of the issue card: the Flow run is finished, its branch can be built and
 * installed on this phone. Build progress — steps with a status dot, the log is collapsed.
 *
 * The daemon installs it itself over adb if it sees this phone; otherwise (`mode = "apk"`) it builds an APK, the phone
 * downloads it ([apkState]) and opens the system installer ([onOpenInstaller]).
 */
@Composable
internal fun FixInstallCard(
    installRun: InstallRun?,
    onInstall: () -> Unit,
    apkState: FixApkState? = null,
    onOpenInstaller: () -> Unit = {},
) {
    val shape = RoundedCornerShape(SnapbugSdkRadii.card)
    val building = installRun?.status == "RUNNING"
    val apkMode = installRun?.mode == InstallRun.MODE_APK
    // Download state — only for this run: a ready APK may be left over from a previous one.
    val apk = apkState?.takeIf { it.runId == installRun?.runId }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SnapbugColors.surfaceContainer)
            .border(1.dp, SnapbugColors.statusSent.copy(alpha = 0.35f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(SnapbugColors.statusSent)
            Text(Strings.fixReadyTitle, style = MaterialTheme.typography.titleSmall)
        }
        Text(Strings.fixReadyHint, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        when {
            building -> BusyButton(if (apkMode) Strings.fixBuilding else Strings.installFixRunning)
            apk is FixApkState.Downloading -> BusyButton(Strings.fixDownloading(apk.percent))
            apk is FixApkState.Ready -> SnapbugPrimaryButton(onClick = onOpenInstaller, modifier = Modifier.fillMaxWidth()) {
                Text(Strings.fixOpenInstaller)
            }
            apk is FixApkState.NeedsPermission -> SnapbugPrimaryButton(onClick = onOpenInstaller, modifier = Modifier.fillMaxWidth()) {
                Text(Strings.fixAllowInstall)
            }
            else -> SnapbugPrimaryButton(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                Text(Strings.installFix)
            }
        }
        when (apk) {
            is FixApkState.Ready -> if (apk.installerShown) {
                Text(Strings.fixOpeningInstaller, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
            }
            is FixApkState.NeedsPermission ->
                Text(Strings.fixNeedsPermission, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
            is FixApkState.Failed -> Text(apk.message, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error)
            else -> Unit
        }
        if (apkMode) {
            Text(Strings.fixApkSignatureHint, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textTertiary)
        }
        installRun?.let { run ->
            run.steps.forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusDot(stepColor(step.status))
                    Text(step.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            run.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.error) }
            if (run.log.isNotBlank()) CollapsibleLog(Strings.installLogTitle, run.log)
        }
    }
}

/** Disabled button with a spinner: a build or download is in progress. */
@Composable
private fun BusyButton(label: String) {
    SnapbugPrimaryButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SnapbugColors.onAccent)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Log under a toggle header: collapsed by default so it doesn't crowd out the card. */
@Composable
internal fun CollapsibleLog(title: String, text: String) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(SnapbugSdkRadii.panel))
                .clickable { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = SnapbugColors.textSecondary,
            )
        }
        if (open) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(SnapbugSdkRadii.panel))
                    .background(SnapbugColors.surfaceContainerLow).padding(12.dp),
            ) {
                Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = SnapbugColors.textSecondary)
            }
        }
    }
}

/**
 * The analysis log as a one-line strip pinned at the very bottom of the task screen: collapsed it
 * shows the last line, a tap opens the whole log above it — capped and scrollable, so the
 * composer above stays on screen.
 */
@Composable
internal fun PinnedLogStrip(text: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    // A log is read from its tail: open at the latest lines.
    LaunchedEffect(open, text) { if (open) scroll.scrollTo(scroll.maxValue) }
    Column(modifier.fillMaxWidth().background(SnapbugColors.surfaceContainerLow)) {
        if (open) {
            Box(
                Modifier.fillMaxWidth().heightIn(max = LOG_MAX_HEIGHT).verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = SnapbugColors.textSecondary)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { open = !open }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(Strings.logTitle, style = MaterialTheme.typography.labelLarge, color = SnapbugColors.textSecondary)
            Text(
                if (open) "" else text.trimEnd().substringAfterLast('\n'),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = SnapbugColors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (open) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                contentDescription = if (open) Strings.a11yCollapse else Strings.a11yExpand,
                tint = SnapbugColors.textSecondary,
            )
        }
    }
}

private val LOG_MAX_HEIGHT = 240.dp

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
}

private fun stepColor(status: String): Color = when (status) {
    "COMPLETED" -> SnapbugColors.statusSent
    "FAILED" -> SnapbugColors.error
    "RUNNING" -> SnapbugColors.statusLocal
    else -> SnapbugColors.textTertiary
}
