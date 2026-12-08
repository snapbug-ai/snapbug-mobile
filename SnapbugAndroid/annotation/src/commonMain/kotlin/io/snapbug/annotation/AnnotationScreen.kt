package io.snapbug.annotation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

@Composable
fun AnnotationScreen(
    imageBitmap: ImageBitmap,
    strings: AnnotationScreenStrings = AnnotationScreenStrings(),
    /**
     * Не используется: диалога комментария больше нет, комментарий пишется в карточке метки;
     * оставлен ради совместимости API.
     */
    showArrowLabelDialog: Boolean = true,
    enableFirstTimeHint: Boolean = true,
    /**
     * [AnnotationColorScheme.dark] (graphite) by default — the Android SDK's always-dark
     * overlay. RecorderApp and the iOS SDK pass [AnnotationColorScheme.light] to keep the
     * pre-graphite Recorder look; they are out of scope for the graphite redesign.
     */
    colors: AnnotationColorScheme = AnnotationColorScheme.dark(),
    bottomBar: @Composable (annotations: SnapshotStateList<Annotation>) -> Unit,
    onDismiss: () -> Unit,
    /** Поверх скриншота, без масштаба холста (например, индикатор идущей записи голоса). */
    canvasOverlay: @Composable BoxScope.(annotations: List<Annotation>) -> Unit = {},
    /**
     * Кому достанется новая стрелка/рамка, пока идёт запись голоса: клип, отказ (в клипе уже
     * есть отметка — жест отметку не создаёт) или «записи нет». Зовётся, когда жест закончен.
     */
    claimVoiceClip: (annotations: List<Annotation>) -> VoiceClaim = { VoiceClaim.NotRecording },
    /** Действия справа в верхней панели (например, меню ⋮ хозяина экрана). */
    topBarActions: @Composable RowScope.() -> Unit = {},
    /**
     * Отметки экрана. По умолчанию живут только пока экран в композиции; хозяин, которому они
     * нужны дольше (lite открывает редактор вторым шагом и закрывает его), передаёт свой список.
     */
    annotations: SnapshotStateList<Annotation> = remember { mutableStateListOf() },
) {
    // pointerInput не перезапускается на новую лямбду хозяина — читаем всегда свежую.
    val claimVoice by rememberUpdatedState(claimVoiceClip)

    // First-time onboarding hint (finger draws an arrow). Shown once per install;
    // marked seen as soon as it appears so it never returns.
    val onboarding = rememberAnnotationOnboardingState()
    var showFirstTimeHint by remember {
        mutableStateOf(enableFirstTimeHint && !onboarding.hasSeenArrowHint)
    }
    LaunchedEffect(showFirstTimeHint) {
        if (showFirstTimeHint) onboarding.markArrowHintSeen()
    }

    // One tool, one color: the screen only ever draws arrows, in [AnnotationMarkColor].
    // Existing RECT/TEXT/BLUR marks (old drafts, re-opened reports) still render below.
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }

    // Two-finger transform state (pan/zoom)
    var viewScale by remember { mutableStateOf(1f) }
    var viewOffset by remember { mutableStateOf(Offset.Zero) }

    val textMeasurer = rememberTextMeasurer()

    // Selected annotation index (highlighted when tapping arrow on canvas)
    var selectedAnnotationIndex by remember { mutableStateOf(-1) }

    // Drag-move state for selected arrow
    var isDraggingSelected by remember { mutableStateOf(false) }

    // Annotation list scroll state + auto-scroll
    val listState = rememberLazyListState()
    LaunchedEffect(selectedAnnotationIndex) {
        if (selectedAnnotationIndex >= 0) {
            listState.animateScrollToItem(selectedAnnotationIndex)
        }
    }

    fun canvasToImage(offset: Offset): Offset? {
        val mapping = computeImageMapping(imageBitmap.width, imageBitmap.height, canvasSize) ?: return null
        return Offset(mapping.canvasToImageX(offset.x), mapping.canvasToImageY(offset.y))
    }

    AnnotationTheme(colors = colors) {
    val themeColors = AnnotationTheme.colors
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background)
            .systemBarsPadding(),
    ) {
        // Top toolbar: close, undo and the host's actions. No tool chips, no color picker.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolChip(text = "\u2715", isActive = false, onClick = onDismiss)
            Spacer(Modifier.weight(1f))
            ToolChip(text = "\u21B6", isActive = false) {
                if (annotations.isNotEmpty()) annotations.removeAt(annotations.lastIndex)
            }
            topBarActions()
        }

        // Image + Canvas overlay — screenshot card per the Recorder design
        // (surface-container fill, 18dp radius, subtle outline; the screenshot
        // letterboxes inside on the tinted fill).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (annotations.isEmpty()) 1f else 0.65f)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(themeColors.surfaceVariant)
                .border(1.dp, themeColors.outline, RoundedCornerShape(18.dp))
                .onGloballyPositioned { coords ->
                    canvasSize = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                        var multiTouchActive = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) multiTouchActive = true
                            if (multiTouchActive) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                viewScale = (viewScale * zoom).coerceIn(0.5f, 5f)
                                viewOffset += pan
                                dragStart = null
                                dragEnd = null
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = viewScale
                        scaleY = viewScale
                        translationX = viewOffset.x
                        translationY = viewOffset.y
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Screenshot",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }

            fun findAnnotationAtTap(tapOffset: Offset): Int {
                val mapping = computeImageMapping(imageBitmap.width, imageBitmap.height, canvasSize) ?: return -1
                for (i in annotations.indices.reversed()) {
                    val ann = annotations[i]
                    if (ann is Annotation.Arrow) {
                        val from = Offset(mapping.imageToCanvasX(ann.fromX), mapping.imageToCanvasY(ann.fromY))
                        val to = Offset(mapping.imageToCanvasX(ann.toX), mapping.imageToCanvasY(ann.toY))
                        val dist = pointToSegmentDistance(tapOffset, from, to)
                        if (dist < ARROW_TAP_THRESHOLD) return i
                    }
                }
                return -1
            }

            val dragPointerModifier =
                Modifier.pointerInput(annotations.size, selectedAnnotationIndex) {
                    detectTapGestures { offset ->
                        val idx = findAnnotationAtTap(offset)
                        selectedAnnotationIndex = idx
                    }
                }.pointerInput(selectedAnnotationIndex) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            // If dragging starts on the selected arrow, enter move mode
                            val selIdx = selectedAnnotationIndex
                            if (selIdx >= 0 && selIdx < annotations.size) {
                                val ann = annotations[selIdx]
                                if (ann is Annotation.Arrow) {
                                    val mapping = computeImageMapping(imageBitmap.width, imageBitmap.height, canvasSize)
                                    if (mapping != null) {
                                        val from = Offset(mapping.imageToCanvasX(ann.fromX), mapping.imageToCanvasY(ann.fromY))
                                        val to = Offset(mapping.imageToCanvasX(ann.toX), mapping.imageToCanvasY(ann.toY))
                                        val dist = pointToSegmentDistance(offset, from, to)
                                        if (dist < ARROW_TAP_THRESHOLD) {
                                            isDraggingSelected = true
                                            dragStart = offset
                                            dragEnd = offset
                                            return@detectDragGestures
                                        }
                                    }
                                }
                            }
                            // Otherwise, draw a new annotation
                            selectedAnnotationIndex = -1
                            dragStart = offset
                            dragEnd = offset
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            dragEnd = change.position
                            if (isDraggingSelected) {
                                val prev = dragStart ?: return@detectDragGestures
                                val cur = change.position
                                val mapping = computeImageMapping(imageBitmap.width, imageBitmap.height, canvasSize)
                                    ?: return@detectDragGestures
                                val selIdx = selectedAnnotationIndex
                                if (selIdx >= 0 && selIdx < annotations.size) {
                                    val ann = annotations[selIdx]
                                    if (ann is Annotation.Arrow) {
                                        val dx = (cur.x - prev.x) / mapping.fitScale
                                        val dy = (cur.y - prev.y) / mapping.fitScale
                                        annotations[selIdx] = ann.copy(
                                            fromX = ann.fromX + dx,
                                            fromY = ann.fromY + dy,
                                            toX = ann.toX + dx,
                                            toY = ann.toY + dy,
                                        )
                                    }
                                }
                                dragStart = cur
                            }
                        },
                        onDragEnd = {
                            if (isDraggingSelected) {
                                isDraggingSelected = false
                                dragStart = null
                                dragEnd = null
                                return@detectDragGestures
                            }
                            val start = dragStart
                            val end = dragEnd
                            if (start != null && end != null) {
                                val distance = sqrt(
                                    (end.x - start.x) * (end.x - start.x) +
                                        (end.y - start.y) * (end.y - start.y),
                                )
                                if (distance >= MIN_DRAG_DISTANCE) {
                                    val imgStart = canvasToImage(start)
                                    val imgEnd = canvasToImage(end)
                                    if (imgStart != null && imgEnd != null) {
                                        val claim = claimVoice(annotations)
                                        if (claim != VoiceClaim.Rejected) {
                                            val clip = (claim as? VoiceClaim.Clip)?.clip
                                            annotations.add(newArrow(imgStart, imgEnd, voiceClip = clip))
                                        }
                                    }
                                }
                            }
                            dragStart = null
                            dragEnd = null
                        },
                        onDragCancel = {
                            isDraggingSelected = false
                            dragStart = null
                            dragEnd = null
                        },
                    )
                }

            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = viewScale
                        scaleY = viewScale
                        translationX = viewOffset.x
                        translationY = viewOffset.y
                    }
                    .then(dragPointerModifier),
            ) {
                val mapping = computeImageMapping(imageBitmap.width, imageBitmap.height, canvasSize)

                annotations.forEachIndexed { index, annotation ->
                    val color = markColorOf(annotation)
                    val isSelected = index == selectedAnnotationIndex
                    drawAnnotationMapped(
                        annotation, color, textMeasurer, mapping,
                        textLabelBgColor = themeColors.textLabelBg,
                        number = markNumberAt(annotations, index),
                        // The selected arrow gets a wider halo instead of the old colored glow.
                        haloWidthRatio = if (isSelected) SELECTED_HALO_WIDTH_RATIO else HALO_WIDTH_RATIO,
                    )
                }

                // Live preview during drag
                val start = dragStart
                val end = dragEnd
                if (start != null && end != null && !isDraggingSelected) {
                    val imgStart = canvasToImage(start)
                    val imgEnd = canvasToImage(end)
                    if (imgStart != null && imgEnd != null) {
                        drawAnnotationMapped(
                            newArrow(imgStart, imgEnd),
                            AnnotationMarkColor.copy(alpha = 0.5f), textMeasurer, mapping,
                            haloColor = AnnotationMarkHaloColor.copy(alpha = 0.5f),
                        )
                    }
                }
            }
            canvasOverlay(annotations)
        }

        // Annotation list
        if (annotations.isNotEmpty()) {
            AnnotationList(
                annotations = annotations,
                strings = strings,
                selectedIndex = selectedAnnotationIndex,
                listState = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.35f),
                onLabelChange = { index, text ->
                    if (index in annotations.indices) {
                        val label = text.ifBlank { null }
                        when (val ann = annotations[index]) {
                            is Annotation.Arrow -> annotations[index] = ann.copy(label = label)
                            is Annotation.Rect -> annotations[index] = ann.copy(label = label)
                            else -> {}
                        }
                    }
                },
                onDelete = { index ->
                    if (selectedAnnotationIndex == index) selectedAnnotationIndex = -1
                    annotations.removeAt(index)
                },
                onSelect = { index ->
                    selectedAnnotationIndex = index
                },
            )
        }

        // Bottom bar slot
        bottomBar(annotations)
    }

        // First-time coaching overlay (finger draws an arrow)
        if (showFirstTimeHint) {
            FirstTimeArrowHintOverlay(
                strings = strings,
                colors = themeColors,
                onDismiss = { showFirstTimeHint = false },
            )
        }
    } // Box
    } // AnnotationTheme
}
