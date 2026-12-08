package io.snapbug.sdk.debugfeedback.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.annotation.AnnotationData
import io.snapbug.annotation.toAnnotationData
import io.snapbug.sdk.debugfeedback.annotation.AnnotationScreen
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The SDK theme is now Snapbug graphite (dark) — this video canvas no longer needs
// locally-pinned colors, it reduces to the shared SnapbugColors tokens (one accent).
private val BackgroundColor = SnapbugColors.surface
private val AccentColor = SnapbugColors.accent
private val MutedText = SnapbugColors.textSecondary

/**
 * Review screen shown after Desktop processes the video draft.
 * Displays extracted frames (tappable for annotation), editable transcript,
 * and description field.
 */
@Composable
internal fun ReviewScreen(
    draftId: String,
    frames: List<FrameRef>,
    transcript: String,
    description: String,
    sending: Boolean,
    onFrameToggle: (String) -> Unit,
    onFrameAnnotated: (frameId: String, annotations: List<AnnotationData>) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
) {
    ReviewContent(
        draftId = draftId,
        frames = frames,
        transcript = transcript,
        description = description,
        sending = sending,
        onFrameToggle = onFrameToggle,
        onFrameAnnotated = onFrameAnnotated,
        onTranscriptChange = onTranscriptChange,
        onDescriptionChange = onDescriptionChange,
        onSend = onSend,
        onCancel = onCancel,
        loadFrame = ::fetchFrameFromDesktop,
    )
}

/** Original extracted frame from the desktop draft API; `null` — not available (yet). */
private suspend fun fetchFrameFromDesktop(draftId: String, frameId: String): Bitmap? {
    val result = withContext(Dispatchers.IO) { DraftApiClient().fetchFrame(draftId, frameId) }
    return result.getOrNull()?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
}

/**
 * Stateless body of [ReviewScreen]. [loadFrame] supplies each frame's bitmap — the desktop draft
 * API in the app, a generated bitmap in the screenshot tests.
 */
@Composable
internal fun ReviewContent(
    draftId: String,
    frames: List<FrameRef>,
    transcript: String,
    description: String,
    sending: Boolean,
    onFrameToggle: (String) -> Unit,
    onFrameAnnotated: (frameId: String, annotations: List<AnnotationData>) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    loadFrame: suspend (draftId: String, frameId: String) -> Bitmap?,
) {
    // Frame annotation editing state
    var editingFrameId by remember { mutableStateOf<String?>(null) }
    var editingBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // If editing a frame, show the AnnotationScreen overlay
    val currentEditingId = editingFrameId
    if (currentEditingId != null && editingBitmap != null) {
        AnnotationScreen(
            screenshotBitmap = editingBitmap!!,
            description = "",
            onDescriptionChange = {},
            isRecording = false,
            audioLabel = "",
            onToggleRecord = {},
            isTranscribing = false,
            onRecordVideo = {},
            categoryChecks = emptyMap(),
            onCategoryToggle = { _, _ -> },
            showConsentSection = false,
            showAskAi = false,
            // Описание кадра здесь некуда сохранить — поле только мешало (SNA-272).
            showDescription = false,
            onSend = { annotations ->
                // Coordinates are in frame pixel space — normalize against the
                // edited frame bitmap, not the (unreliable) canvas size.
                val frameWidth = editingBitmap!!.width.toFloat()
                val frameHeight = editingBitmap!!.height.toFloat()
                // Convert annotations to normalized metadata
                val annotationDataList = annotations.mapIndexed { index, annotation ->
                    annotation.toAnnotationData(
                        imageWidth = frameWidth,
                        imageHeight = frameHeight,
                        id = "${currentEditingId}_ann_$index",
                    )
                }
                onFrameAnnotated(currentEditingId, annotationDataList)
                editingFrameId = null
                editingBitmap = null
            },
            onAskAi = {},
            onDismiss = {
                editingFrameId = null
                editingBitmap = null
            },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundColor)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        // Header
        TextButton(onClick = onCancel) { Text(Strings.cancel, color = MutedText) }

        Spacer(Modifier.height(8.dp))

        // Frames grid
        Text(Strings.extractedFrames, color = MutedText, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))

        val columns = if (frames.size <= 4) 2 else 3
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(items = frames, key = { it.frameId }) { frame ->
                FrameThumbnail(
                    draftId = draftId,
                    frame = frame,
                    loadFrame = loadFrame,
                    onToggle = { onFrameToggle(frame.frameId) },
                    onEdit = { bitmap ->
                        editingFrameId = frame.frameId
                        editingBitmap = bitmap
                    },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Transcript
        Text(Strings.transcriptEditable, color = MutedText, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = transcript,
            onValueChange = onTranscriptChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
            placeholder = { Text(Strings.transcriptPlaceholder) },
            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
        )

        Spacer(Modifier.height(12.dp))

        // Description
        Text(Strings.description, color = MutedText, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = description,
            onValueChange = onDescriptionChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
            placeholder = { Text(Strings.descriptionPlaceholder) },
            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
        )

        Spacer(Modifier.height(20.dp))

        // Send — the single accent CTA on this screen.
        SnapbugPrimaryButton(
            onClick = onSend,
            modifier = Modifier.fillMaxWidth(),
            enabled = !sending && (description.isNotBlank() || transcript.isNotBlank())
                && frames.any { it.selected },
        ) {
            if (sending) {
                CircularProgressIndicator(
                    color = SnapbugColors.onAccent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text(Strings.send)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

internal data class FrameRef(
    val frameId: String,
    val selected: Boolean,
    val annotations: List<AnnotationData> = emptyList(),
) {
    val isAnnotated: Boolean get() = annotations.isNotEmpty()
}

@Composable
private fun FrameThumbnail(
    draftId: String,
    frame: FrameRef,
    onToggle: () -> Unit,
    onEdit: (Bitmap) -> Unit,
    loadFrame: suspend (draftId: String, frameId: String) -> Bitmap?,
) {
    var bitmap by remember(draftId, frame.frameId) {
        mutableStateOf<Bitmap?>(null)
    }

    LaunchedEffect(draftId, frame.frameId) {
        // Fetch original frame from Desktop
        loadFrame(draftId, frame.frameId)?.let { bitmap = it }
    }

    val borderColor = if (frame.selected) AccentColor else SnapbugColors.outlineVariant
    val isAnnotated = frame.isAnnotated
    val frameShape = RoundedCornerShape(SnapbugSdkRadii.small)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 16f)
            .background(SnapbugColors.surfaceContainerLowest, frameShape)
            .border(2.dp, borderColor, frameShape)
            .clickable {
                val bmp = bitmap
                if (bmp != null) onEdit(bmp)
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = frame.frameId,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (!frame.selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SnapbugColors.surface.copy(alpha = 0.55f)),
                )
            }
        } else {
            CircularProgressIndicator(color = AccentColor, strokeWidth = 2.dp)
        }

        // Annotation indicator (top-left)
        if (isAnnotated) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(22.dp)
                    .background(AccentColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("\u270E", color = SnapbugColors.onAccent, fontSize = 12.sp)
            }
        }

        // Selection checkmark (top-right)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(22.dp)
                .background(
                    if (frame.selected) AccentColor else SnapbugColors.surface.copy(alpha = 0.6f),
                    CircleShape,
                )
                .clickable { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            if (frame.selected) {
                Text("\u2713", color = SnapbugColors.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
