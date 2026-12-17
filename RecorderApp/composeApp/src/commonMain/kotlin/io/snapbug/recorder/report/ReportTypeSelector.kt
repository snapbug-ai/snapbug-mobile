package io.snapbug.recorder.report

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.theme.RecorderColors
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.SnapbugReports
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.report_type_auto
import recorderapp.composeapp.generated.resources.report_type_bug
import recorderapp.composeapp.generated.resources.report_type_idea
import recorderapp.composeapp.generated.resources.report_type_label

/**
 * "Auto · Bug · Idea" for the report on this screen only: it opens on Auto and the send takes the
 * choice (SnapbugReports.reportType). Auto lets the desktop decide.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportTypeSelector(modifier: Modifier = Modifier) {
    var selected by remember {
        SnapbugReports.reportType = null
        mutableStateOf<ReportType?>(null)
    }
    val options: List<Pair<ReportType?, String>> = listOf(
        null to stringResource(Res.string.report_type_auto),
        ReportType.BUG to stringResource(Res.string.report_type_bug),
        ReportType.IDEA to stringResource(Res.string.report_type_idea),
    )
    Column(modifier = modifier) {
        Text(
            text = stringResource(Res.string.report_type_label),
            color = RecorderColors.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = selected == value,
                    onClick = {
                        selected = value
                        SnapbugReports.reportType = value
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = RecorderColors.accent.copy(alpha = 0.16f),
                        activeContentColor = RecorderColors.primaryContainer,
                        activeBorderColor = RecorderColors.accent,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = RecorderColors.textSecondary,
                        inactiveBorderColor = RecorderColors.outlineVariant,
                    ),
                    label = { Text(label, fontSize = 13.sp) },
                    icon = {},
                )
            }
        }
    }
}
