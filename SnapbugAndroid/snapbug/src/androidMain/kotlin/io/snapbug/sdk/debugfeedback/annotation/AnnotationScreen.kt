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
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors

/**
 * Description field border lekala (`docs/superpowers/specs/.../design.md` §field): the
 * idle/focus border alphas are literal Flow values with no matching semantic token
 * (mirrors how `SnapbugDesktop`'s `SnapbugButton.kt` keeps its own literal hover tones).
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
    /** Пока [isRecording]: таймер и уровни для плашки записи поверх скриншота. */
    recordingSeconds: Int = 0,
    recordingLevels: List<Float> = emptyList(),
    /** «Аудио 0:12» рядом с микрофоном, когда запись уже приложена. */
    attachedAudioLabel: String? = null,
    /** Идущий клип голоса (`null` — запись остановлена): плашка считает по нему адресата. */
    currentVoiceClip: Int? = null,
    /** Растёт на каждую отклонённую вторую отметку в клипе — «Следующая отметка» мигает. */
    nextPulse: Int = 0,
    /** «Следующая отметка»: закрыть клип и сразу начать новый. */
    onNextClip: () -> Unit = {},
    /** Решение записи по новой стрелке/рамке — передаётся общему экрану. */
    claimVoiceClip: (List<Annotation>) -> VoiceClaim = { VoiceClaim.NotRecording },
    /** Отдаёт хозяину живой список отметок: «Стоп» по лимиту решает по нему судьбу клипа. */
    bindAnnotations: (List<Annotation>) -> Unit = {},
    /** Скриншот-фикстуры: открыть лист «Данные к отчёту» сразу. */
    initialReportDataSheetOpen: Boolean = false,
    /** Галочка «Автопилот» ([reportAutopilot]): только у полного SDK — у лайта «Починить» с телефона нет. */
    showAutopilot: Boolean = true,
    /**
     * Отметки экрана, когда ими владеет хозяин: шторка отчёта (SNA-268) открывает редактор
     * вторым шагом и закрывает его, а отметки должны остаться. `null` — живут с экраном.
     */
    annotations: SnapshotStateList<Annotation>? = null,
    /**
     * Не `null` — редактор открыт из шторки: главная кнопка вместо «Отправить» — эта
     * («Готово», [onDone]), отправка идёт из шторки.
     */
    doneLabel: String? = null,
    onDone: () -> Unit = {},
    /**
     * Поле описания в нижней панели. Из шторки (SNA-272) его нет: описание пишут в шторке, а здесь
     * только отметки, их комментарии («#N: …») и голос. Остаётся у пути без шторки (FAB-оверлей).
     */
    showDescription: Boolean = true,
    /** Цвета редактора: акцент темы шторки хоста ([io.snapbug.annotation.editorColors]). */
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
                            // Без поля: «Аудио 0:12» — рядом с микрофоном, видео — справа.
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
                    // «Аудио 0:12» — подписью под микрофоном, а не в ряду: в ряду она отнимала
                    // ширину у поля описания (SNA-112).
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
                        // Пока идёт запись голоса, «Отправить» неактивна — сначала «Стоп».
                        // «Готово» (из шторки) активна всегда: хозяин сам закроет клип.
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
 * «Автопилот»: прогон «Починить» по этому отчёту принимает вопросы и план сам. Выбор запоминается
 * ([reportAutopilot]) и читается при сборке отчёта — экрану не нужно передавать его в отправку.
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

/** «⋮» in the top bar: one item, «Данные к отчёту · N», which opens [ReportDataSheet]. */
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
