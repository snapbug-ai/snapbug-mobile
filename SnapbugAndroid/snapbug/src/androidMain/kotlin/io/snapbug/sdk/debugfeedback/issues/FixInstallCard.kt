package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.debugfeedback.install.FixApkState
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.plugins.debugfeedback.InstallRun
import io.snapbug.tokens.SnapbugColors

/**
 * «Фикс готов» вверху карточки issue: прогон Flow завершён, его ветку можно собрать и
 * поставить на этот телефон. Ход сборки — шаги с точкой статуса, лог свёрнут.
 *
 * Демон ставит сам по adb, если видит этот телефон; иначе (`mode = "apk"`) собирает APK, телефон
 * скачивает его ([apkState]) и открывает системный установщик ([onOpenInstaller]).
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
    // Состояние загрузки — только этого прогона: от прошлого мог остаться готовый APK.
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

/** Неактивная кнопка с крутилкой: идёт сборка или загрузка. */
@Composable
private fun BusyButton(label: String) {
    SnapbugPrimaryButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SnapbugColors.onAccent)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Лог под заголовком-переключателем: по умолчанию свёрнут, чтобы не вытеснять карточку. */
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
