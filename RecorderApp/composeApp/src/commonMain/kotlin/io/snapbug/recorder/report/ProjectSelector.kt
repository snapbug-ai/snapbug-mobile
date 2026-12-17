package io.snapbug.recorder.report

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.recorder.designsystem.RecorderRadii
import io.snapbug.recorder.theme.RecorderColors
import io.snapbug.sdk.debugfeedback.SnapbugReports
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.report_project_label
import recorderapp.composeapp.generated.resources.report_project_not_chosen

/**
 * Desktop project for the report on this screen only: it opens on "not chosen" (the desktop
 * decides) and the send takes the choice (SnapbugReports.project). Hidden while no project list
 * was ever received from a desktop.
 */
@Composable
fun ProjectSelector(projects: List<ProjectRef>, modifier: Modifier = Modifier) {
    var selected by remember {
        SnapbugReports.project = null
        mutableStateOf<ProjectRef?>(null)
    }
    if (projects.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val notChosen = stringResource(Res.string.report_project_not_chosen)
    val shape = RoundedCornerShape(RecorderRadii.sm)

    fun choose(project: ProjectRef?) {
        selected = project
        SnapbugReports.project = project
        expanded = false
    }

    Column(modifier = modifier) {
        Text(
            text = stringResource(Res.string.report_project_label),
            color = RecorderColors.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, RecorderColors.outlineVariant, shape)
                    .background(RecorderColors.surfaceContainer, shape)
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = selected?.label ?: notChosen,
                    color = if (selected != null) RecorderColors.onSurface else RecorderColors.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = RecorderColors.textSecondary)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = RecorderColors.surfaceContainerHigh,
            ) {
                DropdownMenuItem(
                    text = { Text(notChosen, color = RecorderColors.textSecondary, fontSize = 13.sp) },
                    onClick = { choose(null) },
                )
                projects.forEach { project ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                project.label,
                                color = if (project == selected) RecorderColors.primaryContainer else RecorderColors.onSurface,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = { choose(project) },
                    )
                }
            }
        }
    }
}
