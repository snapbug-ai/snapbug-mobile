package io.snapbug.sdk.debugfeedback.annotation

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.sdk.R
import io.snapbug.annotation.AiPillButton
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationScreen as SharedAnnotationScreen
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.AnnotationTheme
import io.snapbug.annotation.GradientPillButton
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.VoiceClaim
import io.snapbug.annotation.voiceTarget
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors

/**
 * Description field border: the idle/focus border alphas are literal values with no matching
 * semantic token.
 */
private val FieldIdleBorder: Color = Color.White.copy(alpha = 0.045f)
private val FieldFocusBorder: Color = SnapbugColors.accent.copy(alpha = 0.42f)

/**
 * Human-readable label for a report data category (UI-only; not part of the shared enum).
 * Shared with the iOS overlay through [Strings] so the two platforms cannot drift.
 */
internal fun reportDataCategoryLabel(category: ReportDataCategory): String = when (category) {
    ReportDataCategory.SCREENSHOT -> Strings.categoryScreenshot
    ReportDataCategory.ANALYTICS -> Strings.categoryAnalytics
    ReportDataCategory.CRASH -> Strings.categoryCrash
    ReportDataCategory.LOGS -> Strings.categoryLogs
    ReportDataCategory.NETWORK_BODIES -> Strings.categoryNetwork
    ReportDataCategory.SHARED_PREFS -> Strings.categoryPrefs
}

@Composable
internal fun AnnotationScreen(
    screenshotBitmap: Bitmap,
    description: String,
    onDescriptionChange: (String) -> Unit,
    isRecording: Boolean,
    audioLabel: String,
    onToggleRecord: () -> Unit,
    isTranscribing: Boolean,
    onRecordVideo: () -> Unit,
    categoryChecks: Map<ReportDataCategory, Boolean>,
    onCategoryToggle: (ReportDataCategory, Boolean) -> Unit,
    onSend: (annotations: List<Annotation>) -> Unit,
    onAskAi: (annotations: List<Annotation>) -> Unit,
    onDismiss: () -> Unit,
    showConsentSection: Boolean = true,
    showAskAi: Boolean = true,
    /** While [isRecording]: timer and levels for the recording pill over the screenshot. */
    recordingSeconds: Int = 0,
    recordingLevels: List<Float> = emptyList(),
    /** "Audio 0:12" next to the mic once a recording is attached. */
    attachedAudioLabel: String? = null,
    /** The current voice clip (`null` means recording stopped): the pill derives the target from it. */
    currentVoiceClip: Int? = null,
    /** Bumped on every rejected second mark in a clip, so "Next mark" blinks. */
    nextPulse: Int = 0,
    /** "Next mark": close the clip and start a new one right away. */
    onNextClip: () -> Unit = {},
    /** Recording decision for a new arrow/box, passed to the shared screen. */
    claimVoiceClip: (List<Annotation>) -> VoiceClaim = { VoiceClaim.NotRecording },
    /** Hands the owner the live list of marks: a limit "Stop" decides the clip's fate from it. */
    bindAnnotations: (List<Annotation>) -> Unit = {},
    /** Screenshot fixtures: open the "Report data" sheet right away. */
    initialReportDataSheetOpen: Boolean = false,
    /** "Autopilot" checkbox ([reportAutopilot]): full SDK only, lite has no "Fix" from the phone. */
    showAutopilot: Boolean = true,
    /**
     * Screen marks when the owner holds them: the report sheet opens the editor
     * as a second step and closes it, and the marks must survive. `null` means they live with the screen.
     */
    annotations: SnapshotStateList<Annotation>? = null,
    /**
     * Non-`null` means the editor was opened from the sheet: the main button is this one instead of
     * "Send" ("Done", [onDone]), and sending happens from the sheet.
     */
    doneLabel: String? = null,
    onDone: () -> Unit = {},
    /**
     * Description field in the bottom panel. Absent when opened from the sheet: the description is written there, and here
     * only marks, their comments ("#N: …") and voice. Kept for the no-sheet path (FAB overlay).
     */
    showDescription: Boolean = true,
    /** Editor colors: the accent of the host sheet theme ([io.snapbug.annotation.editorColors]). */
    colors: AnnotationColorScheme = AnnotationColorScheme.dark(),
) {
    val imageBitmap = remember(screenshotBitmap) { screenshotBitmap.asImageBitmap() }
    var reportDataSheetOpen by remember { mutableStateOf(initialReportDataSheetOpen) }
    // System back closes the sheet instead of finishing the host (and losing the draft).
    // Hosts without a back dispatcher owner (the in-app overlay in a plain ComposeView) skip
    // it: BackHandler would throw there.
    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler(enabled = reportDataSheetOpen) { reportDataSheetOpen = false }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SharedAnnotationScreen(
            imageBitmap = imageBitmap,
            strings = DebugFeedbackAnnotationStrings,
            colors = colors,
            topBarActions = {
                if (showConsentSection) {
                    ReportDataMenu(
                        enabledCount = categoryChecks.count { it.value },
                        onOpenReportData = { reportDataSheetOpen = true },
                    )
                }
            },
            bottomBar = { annotations ->
                LaunchedEffect(annotations) { bindAnnotations(annotations) }
                val colors = AnnotationTheme.colors
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showDescription) OutlinedTextField(
                            value = description,
                            onValueChange = onDescriptionChange,
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(Strings.describeIssue, color = SnapbugColors.textQuaternary) },
                            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.onSurface,
                                unfocusedTextColor = colors.onSurface,
                                cursorColor = colors.accent,
                                focusedBorderColor = FieldFocusBorder,
                                unfocusedBorderColor = FieldIdleBorder,
                                focusedContainerColor = SnapbugColors.surfaceContainerLow,
                                unfocusedContainerColor = SnapbugColors.surfaceContainerLow,
                            ),
                            maxLines = 2,
                        )
                        if (isTranscribing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = colors.accent,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            IconToolChip(
                                iconRes = if (isRecording) R.drawable.snapbug_ic_stop else R.drawable.snapbug_ic_mic,
                                contentDescription = if (isRecording) Strings.a11yStopVoice else Strings.a11yRecordVoice,
                                isActive = isRecording,
                                onClick = onToggleRecord,
                            )
                        }
                        if (!showDescription) {
                            // No field: "Audio 0:12" next to the mic, video on the right.
                            Text(
                                text = if (!isTranscribing && !isRecording) attachedAudioLabel.orEmpty() else "",
                                color = colors.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        IconToolChip(
                            iconRes = R.drawable.snapbug_ic_video,
                            contentDescription = Strings.a11yRecordVideo,
                            isActive = false,
                            onClick = onRecordVideo,
                        )
                    }
                    // "Audio 0:12" as a caption under the mic, not in the row: in the row it took
                    // width away from the description field.
                    if (showDescription && !isTranscribing && !isRecording && attachedAudioLabel != null) {
                        Text(
                            text = attachedAudioLabel,
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.End)
                                .padding(end = 16.dp, bottom = 4.dp),
                        )
                    }
                    if (showAutopilot) ReportTypeRow()
                    if (showAutopilot) AutopilotRow()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (showAskAi) {
                            AiPillButton(
                                text = "✦ ${Strings.menuAskAi}",
                                modifier = Modifier.weight(1f),
                                onClick = { onAskAi(annotations.toList()) },
                            )
                        }
                        // While voice is recording, "Send" is disabled: "Stop" first.
                        // "Done" (from the sheet) is always enabled: the owner closes the clip itself.
                        if (doneLabel != null) {
                            GradientPillButton(text = doneLabel, modifier = Modifier.weight(1f), onClick = onDone)
                        } else {
                            GradientPillButton(
                                text = Strings.send,
                                modifier = Modifier.weight(1f).alpha(if (isRecording) 0.4f else 1f),
                                onClick = { if (!isRecording) onSend(annotations.toList()) },
                            )
                        }
                    }
                }
            },
            onDismiss = onDismiss,
            canvasOverlay = { annotations ->
                if (isRecording) {
                    val target = voiceTarget(annotations, currentVoiceClip)
                    VoiceRecordingOverlay(
                        elapsedSeconds = recordingSeconds,
                        levels = recordingLevels,
                        targetLabel = target?.let { Strings.annotationVoiceTarget(it.number, it.claimed) }.orEmpty(),
                        nextPulse = nextPulse,
                        onNext = onNextClip,
                        onStop = onToggleRecord,
                        modifier = Modifier.align(Alignment.TopCenter),
                        accent = colors.accent,
                    )
                }
            },
            claimVoiceClip = claimVoiceClip,
            annotations = annotations ?: remember { mutableStateListOf() },
        )
        if (showConsentSection && reportDataSheetOpen) {
            ReportDataSheet(
                categoryChecks = categoryChecks,
                onCategoryToggle = onCategoryToggle,
                onDismiss = { reportDataSheetOpen = false },
            )
        }
    }
}

/**
 * "Autopilot": the "Fix" run for this report accepts questions and the plan on its own. The choice is remembered
 * ([reportAutopilot]) and read when the report is built, so the screen doesn't need to pass it to sending.
 */
@Composable
private fun AutopilotRow() {
    val colors = AnnotationTheme.colors
    var enabled by remember { mutableStateOf(reportAutopilot.isEnabled()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = Strings.autopilot, color = colors.onSurface, fontSize = 14.sp)
            Text(text = Strings.autopilotHint, color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
        Switch(
            checked = enabled,
            onCheckedChange = {
                enabled = it
                reportAutopilot.setEnabled(it)
            },
            colors = SwitchDefaults.colors(checkedTrackColor = colors.accent),
        )
    }
}

/**
 * "Auto · Bug · Idea" for this report only: every screen starts from "Auto" and the send takes the
 * choice ([reportTypeChoice]). "Auto" lets the desktop decide from the text and voice.
 */
@Composable
private fun ReportTypeRow() {
    val colors = AnnotationTheme.colors
    var selected by remember {
        reportTypeChoice.reset()
        // No project picker here: drop one left by another send screen so it can't ride along.
        reportProjectChoice.reset()
        mutableStateOf<ReportType?>(null)
    }
    val options = listOf<Pair<ReportType?, String>>(
        null to Strings.reportTypeAuto,
        ReportType.BUG to Strings.reportTypeBug,
        ReportType.IDEA to Strings.reportTypeIdea,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = Strings.reportType, color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
        SingleChoiceSegmentedButtonRow {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = selected == value,
                    onClick = {
                        selected = value
                        reportTypeChoice.set(value)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = colors.accent.copy(alpha = 0.18f),
                        activeContentColor = colors.onSurface,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = colors.onSurfaceVariant,
                    ),
                    icon = {},
                ) { Text(label, fontSize = 12.sp) }
            }
        }
    }
}

/**
 * [ToolChip] with a vector icon instead of a text glyph: emoji (🎤/📹/⏹) render as colour
 * bitmaps from the host's emoji font and ignore the theme. Same shape, padding and colours as
 * the shared chip; the 20dp icon matches the text chip's line height, so both rows line up.
 */
@Composable
private fun IconToolChip(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (isActive) colors.activeTool else colors.surface)
            .border(1.dp, if (isActive) colors.activeTool else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (isActive) colors.onActiveTool else colors.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** "⋮" in the top bar: one item, "Report data · N", which opens [ReportDataSheet]. */
@Composable
private fun ReportDataMenu(enabledCount: Int, onOpenReportData: () -> Unit) {
    val colors = AnnotationTheme.colors
    var expanded by remember { mutableStateOf(false) }
    // Box + DropdownMenu, not ExposedDropdownMenuBox: stable across the Material3 versions
    // host apps ship (see BranchDropdown in AskAiScreen).
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = Strings.a11yMore,
                tint = colors.onSurfaceVariant,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("${Strings.reportDataTitle} · $enabledCount") },
                onClick = {
                    expanded = false
                    onOpenReportData()
                },
            )
        }
    }
}

/**
 * Bottom sheet with the report data switches. Drawn in the screen's own composition (scrim +
 * bottom-anchored panel) rather than as Material3 `ModalBottomSheet`: that API is experimental
 * in the Material3 the SDK compiles against and its signature changed between versions, so a
 * host app shipping another Material3 would hit NoSuchMethodError. It also opens a separate
 * window, which the screenshot capture (root view only) does not see. Outside the shared
 * screen's theme provider, [AnnotationTheme.colors] falls back to the same dark scheme.
 */
@Composable
private fun BoxScope.ReportDataSheet(
    categoryChecks: Map<ReportDataCategory, Boolean>,
    onCategoryToggle: (ReportDataCategory, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AnnotationTheme.colors
    val noRipple = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .matchParentSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = noRipple, indication = null, onClick = onDismiss),
    )
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = SnapbugSdkRadii.panel, topEnd = SnapbugSdkRadii.panel))
            .background(SnapbugColors.surfaceContainerHigh)
            // Swallow taps on the panel so they do not reach the scrim.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 16.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 32.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.onSurfaceVariant.copy(alpha = 0.4f)),
        )
        Text(
            text = Strings.reportDataTitle,
            color = colors.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
        ReportDataCategory.entries.forEach { category ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = reportDataCategoryLabel(category), color = colors.onSurface)
                Switch(
                    checked = categoryChecks[category] == true,
                    onCheckedChange = { onCategoryToggle(category, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.accent),
                )
            }
        }
    }
}
