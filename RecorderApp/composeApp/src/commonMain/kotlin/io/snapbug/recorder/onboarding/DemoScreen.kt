package io.snapbug.recorder.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.onboarding_demo_cta
import recorderapp.composeapp.generated.resources.onboarding_demo_cta_disabled
import recorderapp.composeapp.generated.resources.onboarding_demo_done
import recorderapp.composeapp.generated.resources.onboarding_demo_headline
import recorderapp.composeapp.generated.resources.onboarding_demo_hint
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_appname
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_bug_label
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_cancel
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_profile
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_save
import recorderapp.composeapp.generated.resources.onboarding_demo_mock_status
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private val ArrowColor = Color(0xFFFF5722)
private const val ARROW_HEAD_LENGTH = 30f
private val ARROW_HEAD_ANGLE = kotlin.math.PI / 6.4
private const val STROKE_WIDTH = 6f
private const val MIN_DRAG = 20f

// Hint animation: hand draws arrow from top-left area toward the buggy button
private const val HINT_ARROW_START_X = 0.15f
private const val HINT_ARROW_START_Y = 0.20f
private const val HINT_ARROW_END_X = 0.82f
private const val HINT_ARROW_END_Y = 0.68f

@Composable
fun DemoScreen(onComplete: () -> Unit, onBack: () -> Unit) {
    var arrowStart by remember { mutableStateOf<Offset?>(null) }
    var arrowEnd by remember { mutableStateOf<Offset?>(null) }
    var finalArrow by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var isDone by remember { mutableStateOf(false) }
    var userStartedDrawing by remember { mutableStateOf(false) }

    val textMeasurer = rememberTextMeasurer()
    val bugLabel = stringResource(Res.string.onboarding_demo_mock_bug_label)

    // Hint hand animation
    val infiniteTransition = rememberInfiniteTransition()
    val rawProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )
    // Fade out hint when user starts drawing
    val hintAlpha by animateFloatAsState(
        targetValue = if (userStartedDrawing) 0f else 1f,
        animationSpec = tween(200),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        OnboardingTopBar(currentStep = 8, onBack = onBack)
        Spacer(modifier = Modifier.height(24.dp))

        OnboardingHeadline(stringResource(Res.string.onboarding_demo_headline))
        Spacer(modifier = Modifier.height(8.dp))
        OnboardingSubheadline(
            if (isDone) stringResource(Res.string.onboarding_demo_done)
            else stringResource(Res.string.onboarding_demo_hint)
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Fake buggy UI screenshot
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF1E1E2E))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                // Fake header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2D2D3F)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(Res.string.onboarding_demo_mock_appname), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }

                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2D2D3F))
                        .padding(12.dp),
                ) {
                    Column {
                        Text(stringResource(Res.string.onboarding_demo_mock_profile), color = Color.White, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(stringResource(Res.string.onboarding_demo_mock_status), color = Color(0xFF8888AA), fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // THE BUG: button text cut off
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF4CAF50)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(Res.string.onboarding_demo_mock_save), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .width(50.dp)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFF5722)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(Res.string.onboarding_demo_mock_cancel),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2D2D3F))
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF3D3D5F)),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF3D3D5F)),
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(80.dp)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF3D3D5F)),
                            )
                        }
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isDone) {
                        if (!isDone) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    userStartedDrawing = true
                                    arrowStart = offset
                                    arrowEnd = offset
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    arrowEnd = change.position
                                },
                                onDragEnd = {
                                    val start = arrowStart
                                    val end = arrowEnd
                                    if (start != null && end != null) {
                                        val dist = sqrt(
                                            (end.x - start.x) * (end.x - start.x) +
                                                (end.y - start.y) * (end.y - start.y),
                                        )
                                        if (dist >= MIN_DRAG) {
                                            finalArrow = start to end
                                            isDone = true
                                        }
                                    }
                                    arrowStart = null
                                    arrowEnd = null
                                },
                                onDragCancel = {
                                    arrowStart = null
                                    arrowEnd = null
                                },
                            )
                        }
                    },
            ) {
                fun drawArrow(from: Offset, to: Offset, color: Color) {
                    drawLine(color = color, start = from, end = to, strokeWidth = STROKE_WIDTH)
                    val angle = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
                    val path = Path().apply {
                        moveTo(to.x, to.y)
                        lineTo(
                            to.x - ARROW_HEAD_LENGTH * cos(angle - ARROW_HEAD_ANGLE).toFloat(),
                            to.y - ARROW_HEAD_LENGTH * sin(angle - ARROW_HEAD_ANGLE).toFloat(),
                        )
                        lineTo(
                            to.x - ARROW_HEAD_LENGTH * cos(angle + ARROW_HEAD_ANGLE).toFloat(),
                            to.y - ARROW_HEAD_LENGTH * sin(angle + ARROW_HEAD_ANGLE).toFloat(),
                        )
                        close()
                    }
                    drawPath(path, color)
                }

                finalArrow?.let { (from, to) ->
                    drawArrow(from, to, ArrowColor)
                    val midX = (from.x + to.x) / 2f
                    val midY = (from.y + to.y) / 2f - 20f
                    val labelStyle = TextStyle(color = Color.White, fontSize = 12.sp)
                    val measured = textMeasurer.measure(bugLabel, labelStyle)
                    val padding = 6f
                    drawRoundRect(
                        color = Color(0xCC000000),
                        topLeft = Offset(midX - padding, midY - measured.size.height - padding),
                        size = Size(
                            measured.size.width + padding * 2,
                            measured.size.height + padding * 2,
                        ),
                        cornerRadius = CornerRadius(padding),
                    )
                    drawText(textLayoutResult = measured, topLeft = Offset(midX, midY - measured.size.height))
                }

                val start = arrowStart
                val end = arrowEnd
                if (start != null && end != null && !isDone) {
                    drawArrow(start, end, ArrowColor.copy(alpha = 0.5f))
                }

                // Hint animation: hand drawing an arrow
                if (hintAlpha > 0f && !isDone) {
                    drawHintAnimation(rawProgress, hintAlpha, textMeasurer)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OnboardingPrimaryButton(
            text = if (isDone) stringResource(Res.string.onboarding_demo_cta) else stringResource(Res.string.onboarding_demo_cta_disabled),
            onClick = onComplete,
            enabled = isDone,
        )

        Spacer(modifier = Modifier.height(32.dp))
    }
}

/**
 * Draws animated hint: a hand icon moving from start to end, with an arrow trail behind it.
 *
 * Timeline (rawProgress 0..1):
 * 0.0–0.1: hand appears at start (fade in)
 * 0.1–0.7: hand moves, arrow draws progressively
 * 0.7–0.85: pause — full arrow + hand visible
 * 0.85–1.0: everything fades out
 */
private fun DrawScope.drawHintAnimation(rawProgress: Float, overlayAlpha: Float, textMeasurer: androidx.compose.ui.text.TextMeasurer) {
    val fadeIn = when {
        rawProgress < 0.1f -> rawProgress / 0.1f
        rawProgress < 0.85f -> 1f
        else -> 1f - (rawProgress - 0.85f) / 0.15f
    }.coerceIn(0f, 1f)

    val alpha = fadeIn * overlayAlpha
    if (alpha < 0.01f) return

    val drawProgress = when {
        rawProgress < 0.1f -> 0f
        rawProgress < 0.7f -> (rawProgress - 0.1f) / 0.6f
        else -> 1f
    }.coerceIn(0f, 1f)

    val w = size.width
    val h = size.height
    val from = Offset(w * HINT_ARROW_START_X, h * HINT_ARROW_START_Y)
    val to = Offset(w * HINT_ARROW_END_X, h * HINT_ARROW_END_Y)

    val currentX = from.x + (to.x - from.x) * drawProgress
    val currentY = from.y + (to.y - from.y) * drawProgress
    val currentEnd = Offset(currentX, currentY)

    val hintColor = ArrowColor.copy(alpha = 0.6f * alpha)

    // Draw arrow trail
    if (drawProgress > 0.02f) {
        drawLine(color = hintColor, start = from, end = currentEnd, strokeWidth = STROKE_WIDTH)

        // Draw arrowhead only when mostly drawn
        if (drawProgress > 0.3f) {
            val headAlpha = min(1f, (drawProgress - 0.3f) / 0.2f)
            val angle = atan2((currentEnd.y - from.y).toDouble(), (currentEnd.x - from.x).toDouble())
            val headColor = ArrowColor.copy(alpha = 0.6f * alpha * headAlpha)
            val path = Path().apply {
                moveTo(currentEnd.x, currentEnd.y)
                lineTo(
                    currentEnd.x - ARROW_HEAD_LENGTH * cos(angle - ARROW_HEAD_ANGLE).toFloat(),
                    currentEnd.y - ARROW_HEAD_LENGTH * sin(angle - ARROW_HEAD_ANGLE).toFloat(),
                )
                lineTo(
                    currentEnd.x - ARROW_HEAD_LENGTH * cos(angle + ARROW_HEAD_ANGLE).toFloat(),
                    currentEnd.y - ARROW_HEAD_LENGTH * sin(angle + ARROW_HEAD_ANGLE).toFloat(),
                )
                close()
            }
            drawPath(path, headColor)
        }
    }

    // Draw hand emoji at current position
    val handStyle = TextStyle(fontSize = 28.sp)
    val handLayout = textMeasurer.measure("\u270B", handStyle)
    drawText(
        textLayoutResult = handLayout,
        topLeft = Offset(
            currentEnd.x - handLayout.size.width * 0.3f,
            currentEnd.y - handLayout.size.height * 0.2f,
        ),
        alpha = alpha,
    )
}
