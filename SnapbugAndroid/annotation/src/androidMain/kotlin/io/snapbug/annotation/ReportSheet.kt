package io.snapbug.annotation

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt

// ReportSheetStrings and the slot models (record video, mic, shake, links) live in commonMain
// (ReportSheetModel.kt): the iOS sheet (iosMain ReportSheetController) shares them.

/**
 * Icons the optional slots draw; the host passes its own drawables (this module has no resources).
 * [issues] / [askAi] / [connect] lead the bottom pills of the matching [ReportSheetLinkKind].
 */
class ReportSheetIcons(
    val close: Painter,
    val mic: Painter,
    val stop: Painter,
    val video: Painter,
    val issues: Painter? = null,
    val askAi: Painter? = null,
    val connect: Painter? = null,
)

/**
 * Everything the full SDK adds to the sheet. `null` in [ReportSheet] — the plain `snapbug-lite`
 * sheet: no header ✕, no slots, the layout of the lite release sheet exactly.
 */
class ReportSheetExtras(
    val icons: ReportSheetIcons,
    val closeDescription: String,
    val recordVideo: ReportSheetRecordVideo? = null,
    val mic: ReportSheetMic? = null,
    val shake: ReportSheetShake? = null,
    val links: List<ReportSheetLink> = emptyList(),
    /** "Video added": the sheet carries a recorded video, shown as a plaque under the description. */
    val videoAttached: String? = null,
    /** "More options" block above Send (full SDK only); `null` hides it, as in `snapbug-lite`. */
    val runOptions: ReportSheetRunOptions? = null,
)

/**
 * The ChatGPT-style report sheet shared by `snapbug-lite` and the full SDK: it slides up over the
 * (still visible) app with a thumbnail of the screenshot, a description field and Send. A tap on
 * the thumbnail opens the host's annotation editor ([onMarkUp]; `null` = a static thumbnail with no
 * caption, as for a video, which the desktop cuts into frames); a tap on the dim area, a swipe
 * down or Back closes it ([onDismiss]) — after the slide-out animation, so the activity never
 * vanishes mid-sheet. [previewIsVideo] draws a play glyph over the thumbnail (a video frame).
 *
 * Marks live with the host (the editor is composed only while open); [markCount] badges the
  * thumbnail with how many there are. [theme] is the host app's colors, graphite by default.
 */
@Composable
fun ReportSheet(
    preview: Bitmap,
    markCount: Int,
    description: String,
    onDescriptionChange: (String) -> Unit,
    sending: Boolean,
    strings: ReportSheetStrings,
    onMarkUp: (() -> Unit)?,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
    extras: ReportSheetExtras? = null,
    previewIsVideo: Boolean = false,
    theme: ReportSheetTheme = ReportSheetTheme.Dark,
) {
    val systemDark = isSystemInDarkTheme()
    val colors = remember(theme, systemDark) { SheetPalette(theme.colors(systemDark)) }
    NavigationBarAppearance(lightBackground = !colors.isDark)
    // Two states, not one: AnimatedVisibility instances sharing a MutableTransitionState race —
    // the quicker fade would mark it idle and finish the activity mid-slide. The sheet's own
    // slide decides when it is gone.
    val sheet = remember { MutableTransitionState(false).apply { targetState = true } }
    val scrim = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (sending) return
        closing = true
        sheet.targetState = false
        scrim.targetState = false
    }
    LaunchedEffect(sheet.isIdle, sheet.currentState) {
        if (closing && sheet.isIdle && !sheet.currentState) onDismiss()
    }
    BackHandler { close() }

    // Swipe-down to dismiss: the sheet follows the finger exactly, past the threshold it slides out
    // from where it is, otherwise it springs back from there. The offset is written synchronously —
    // a coroutine per delta would land after onDragStopped and cancel the spring-back mid-way.
    val dismissPx = with(LocalDensity.current) { 120.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta -> drag = (drag + delta).coerceAtLeast(0f) }
    suspend fun settle() {
        if (drag > dismissPx && !sending) close() else animate(drag, 0f) { value, _ -> drag = value }
    }
    // The body scrolls once it hits the height cap; a pull past its top drags the sheet down, the
    // same as on the grabber (the body's scroll consumes the touch before `draggable` sees it).
    val pullDown = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || drag <= 0f) return Offset.Zero
                val back = maxOf(available.y, -drag)
                drag += back
                return Offset(0f, back)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                drag += available.y
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag <= 0f) return Velocity.Zero
                settle()
                return available
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(visibleState = scrim, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
            )
        }
        // Above the keyboard: the IME inset minus the navigation bar the sheet pads for itself.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
        ) {
            val density = LocalDensity.current
            val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
            val statusBar = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
            // Compact like ChatGPT's report sheet: content height, at most ~⅔ of the screen with the
            // app visible above; with the keyboard up it may take what is left above it.
            val maxSheet = if (keyboardOpen) maxHeight - statusBar - 12.dp else maxHeight * SHEET_MAX_FRACTION
            AnimatedVisibility(
                visibleState = sheet,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                Column(
                    modifier = Modifier
                        .offset { IntOffset(0, drag.roundToInt()) }
                        .fillMaxWidth()
                        .heightIn(max = maxSheet)
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .background(colors.surface)
                        // Swallow taps so they don't reach the dim area behind and close the sheet.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .nestedScroll(pullDown)
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { settle() },
                        )
                        .navigationBarsPadding()
                        .padding(top = 10.dp, bottom = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.outline),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        SheetBody(
                            preview, markCount, description, onDescriptionChange, sending, strings,
                            onMarkUp, onSend, ::close, extras, previewIsVideo, colors, theme,
                        )
                    }
                }
            }
        }
    }
}

/** Title, thumbnail + description, the optional slots, Send and the links — the sheet's content. */
@Composable
private fun SheetBody(
    preview: Bitmap,
    markCount: Int,
    description: String,
    onDescriptionChange: (String) -> Unit,
    sending: Boolean,
    strings: ReportSheetStrings,
    onMarkUp: (() -> Unit)?,
    onSend: () -> Unit,
    close: () -> Unit,
    extras: ReportSheetExtras?,
    previewIsVideo: Boolean,
    colors: SheetPalette,
    theme: ReportSheetTheme,
) {
    Spacer(Modifier.height(12.dp))
    if (extras == null) {
        Text(strings.title, color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                strings.title,
                color = colors.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = close, modifier = Modifier.size(40.dp)) {
                Icon(
                    painter = extras.icons.close,
                    contentDescription = extras.closeDescription,
                    tint = colors.muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Thumbnail(preview, markCount, strings.markUp, previewIsVideo, colors, onMarkUp)
        Column(modifier = Modifier.weight(1f)) {
            val mic = extras?.mic
            // A few lines, growing to a cap and then scrolling — not a tall empty box. No
            // autofocus: the sheet opens compact over the app; the keyboard comes on a tap.
            OutlinedTextField(
                value = description,
                onValueChange = onDescriptionChange,
                placeholder = { Text(strings.describe) },
                minLines = DESCRIPTION_MIN_LINES,
                maxLines = DESCRIPTION_MAX_LINES,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.onSurface,
                    unfocusedTextColor = colors.onSurface,
                    focusedContainerColor = colors.field,
                    unfocusedContainerColor = colors.field,
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.outline,
                    cursorColor = colors.accent,
                    focusedPlaceholderColor = colors.muted,
                    unfocusedPlaceholderColor = colors.muted,
                ),
                trailingIcon = if (mic == null) null else {
                    { MicButton(mic, extras.icons, colors) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            val micLabel = mic?.attachedLabel?.takeIf { !mic.recording }
            if (mic != null && mic.recording) {
                VoiceMeter(
                    label = mic.recordingLabel,
                    elapsedSeconds = mic.elapsedSeconds,
                    levels = mic.levels,
                    accent = colors.accent,
                    textColor = colors.onSurface,
                    timerColor = colors.muted,
                    dotColor = colors.danger,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp),
                )
            } else if (micLabel != null) {
                Text(
                    text = micLabel,
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.End).padding(top = 6.dp, end = 4.dp),
                )
            }
            extras?.videoAttached?.let { label ->
                Spacer(Modifier.height(8.dp))
                VideoAttachedPlaque(label, extras.icons.video, colors)
            }
        }
    }
    extras?.shake?.let { shake ->
        Spacer(Modifier.height(8.dp))
        ShakeRow(shake, colors)
    }
    extras?.runOptions?.let { runOptions ->
        Spacer(Modifier.height(8.dp))
        RunOptionsBlock(runOptions, theme, enabled = !sending)
    }
    Spacer(Modifier.height(12.dp))
    // Send row: a small round "record video" button left of Send. While a voice note records it
    // steps aside: one recording at a time.
    Row(verticalAlignment = Alignment.CenterVertically) {
        val record = extras?.recordVideo?.takeIf { extras.mic?.recording != true }
        if (record != null) {
            RecordVideoButton(record, extras.icons.video, colors, enabled = !sending)
            Spacer(Modifier.width(8.dp))
        }
        Button(
            onClick = onSend,
            enabled = !sending,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
                disabledContainerColor = colors.accent.copy(alpha = 0.5f),
                disabledContentColor = colors.onAccent,
            ),
            modifier = Modifier.weight(1f).height(48.dp),
        ) {
            if (sending) {
                CircularProgressIndicator(color = colors.onAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Text(strings.send, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val links = extras?.links.orEmpty()
    if (links.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        LinksRow(links, extras!!.icons, colors, enabled = !sending)
    }
}

/** At most this share of the screen while the keyboard is down (the app stays visible above). */
private const val SHEET_MAX_FRACTION = 0.65f
private const val DESCRIPTION_MIN_LINES = 3
private const val DESCRIPTION_MAX_LINES = 6
private val THUMB_WIDTH = 76.dp
private val THUMB_HEIGHT = 124.dp
private val CONTROL_HEIGHT = 48.dp
private val CONTROL_SHAPE = RoundedCornerShape(12.dp)

/**
 * [ReportSheetColors] as Compose colors, plus the derived tones the sheet draws with: the neutral
  * tonal fill of the secondary buttons and the accent tint of "Connect".
 */
internal class SheetPalette(c: ReportSheetColors) {
    val isDark = c.isDark
    val accent = Color(c.accent)
    val onAccent = Color(c.onAccent)
    val accentText = Color(c.accentText)
    val surface = Color(c.surface)
    val onSurface = Color(c.onSurface)
    val muted = Color(c.mutedText)
    val field = Color(c.fieldBackground)
    val outline = Color(c.outline)
    val scrim = Color(c.scrim)
    val danger = Color(c.danger)
    val onDanger = Color(c.onDanger)

    /** Secondary buttons and neutral pills: the text color at a low alpha over the surface. */
    val tonal = onSurface.copy(alpha = if (isDark) 0.07f else 0.05f)

    /** "Connect" while there is no desktop: the accent at a low alpha. */
    val accentTonal = accent.copy(alpha = if (isDark) 0.16f else 0.10f)

    /** "Connected" dot on the Ask AI pill. */
    val ok = if (isDark) Color(0xFF74C4A0) else Color(0xFF1E8A5A)
}

/**
 * Light navigation-bar icons on the graphite sheet, dark ones on a light sheet (the sheet paints
 * under the navigation bar). Only when composed in an Activity window. The previous look comes
 * back when the sheet leaves composition — the graphite editor replaces it in the same window.
 */
@Composable
private fun NavigationBarAppearance(lightBackground: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(view, lightBackground) {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val controller = (context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val before = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightNavigationBars = lightBackground
        onDispose { if (controller != null && before != null) controller.isAppearanceLightNavigationBars = before }
    }
}

/** The screenshot (with its marks once there are any) and a "Mark up" caption; opens the editor. */
@Composable
private fun Thumbnail(
    preview: Bitmap,
    markCount: Int,
    markUp: String,
    isVideo: Boolean,
    colors: SheetPalette,
    onClick: (() -> Unit)?,
) {
    val image = remember(preview) { preview.asImageBitmap() }
    val shape = RoundedCornerShape(12.dp)
    // As wide as the thumbnail or its one-line caption ("Key moments" in Russian is wider than 76 dp).
    Column(
        modifier = Modifier.widthIn(min = THUMB_WIDTH).clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Image(
                bitmap = image,
                contentDescription = markUp,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(THUMB_WIDTH)
                    .height(THUMB_HEIGHT)
                    .clip(shape)
                    .border(1.dp, colors.outline, shape),
            )
            if (isVideo) PlayGlyph(Modifier.align(Alignment.Center))
            if (markCount > 0) {
                Text(
                    text = markCount.toString(),
                    color = colors.onAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        if (onClick != null) Text(
            markUp,
            color = colors.accentText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
        )
    }
}

/** A white triangle on a dark disc: the thumbnail is a video frame. Drawn, not an emoji glyph. */
@Composable
private fun PlayGlyph(modifier: Modifier) {
    Canvas(modifier = modifier.size(36.dp)) {
        drawCircle(Color.Black.copy(alpha = 0.55f))
        val w = size.width
        val path = Path().apply {
            moveTo(w * 0.40f, w * 0.30f)
            lineTo(w * 0.72f, w * 0.50f)
            lineTo(w * 0.40f, w * 0.70f)
            close()
        }
        drawPath(path, Color.White)
    }
}

/** "● Record video": a round 48 dp secondary button left of Send; the label is its content description. */
@Composable
private fun RecordVideoButton(record: ReportSheetRecordVideo, icon: Painter, colors: SheetPalette, enabled: Boolean) {
    Box(
        modifier = Modifier
            .size(CONTROL_HEIGHT)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(colors.tonal)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = record.label, onClick = record.onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = record.label, tint = colors.danger, modifier = Modifier.size(18.dp))
    }
}

/** "Video added": a neutral plaque under the description of a video report. */
@Composable
private fun VideoAttachedPlaque(label: String, icon: Painter, colors: SheetPalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(CONTROL_SHAPE)
            .background(colors.tonal)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = colors.danger, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MicButton(mic: ReportSheetMic, icons: ReportSheetIcons, colors: SheetPalette) {
    IconButton(onClick = mic.onClick) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(if (mic.recording) colors.danger else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = if (mic.recording) icons.stop else icons.mic,
                contentDescription = if (mic.recording) mic.stopDescription else mic.startDescription,
                tint = if (mic.recording) colors.onDanger else colors.muted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ShakeRow(shake: ReportSheetShake, colors: SheetPalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { shake.onToggle(!shake.enabled) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(shake.label, color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = shake.enabled,
            onCheckedChange = shake.onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                checkedBorderColor = colors.accent,
                uncheckedThumbColor = colors.muted,
                uncheckedTrackColor = colors.field,
                uncheckedBorderColor = colors.outline,
            ),
        )
    }
}

/**
 * The bottom row: two equal pills with icons. "Tasks" with its unread counter, and "Connect"
 * (accent-tinted, no desktop yet) or "Ask AI" (connected, with a green dot).
 */
@Composable
private fun LinksRow(links: List<ReportSheetLink>, icons: ReportSheetIcons, colors: SheetPalette, enabled: Boolean) {
    // Mid-send a link would open an SDK screen over a sheet that is about to close itself.
    Row(
        modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        links.forEach { link -> LinkPill(link, icons, colors, enabled, Modifier.weight(1f)) }
    }
}

@Composable
private fun LinkPill(link: ReportSheetLink, icons: ReportSheetIcons, colors: SheetPalette, enabled: Boolean, modifier: Modifier) {
    val connect = link.kind == ReportSheetLinkKind.CONNECT
    val icon = when (link.kind) {
        ReportSheetLinkKind.ISSUES -> icons.issues
        ReportSheetLinkKind.ASK_AI -> icons.askAi
        ReportSheetLinkKind.CONNECT -> icons.connect
        ReportSheetLinkKind.OTHER -> null
    }
    val content = if (connect) colors.accentText else colors.onSurface
    Row(
        modifier = modifier
            .heightIn(min = CONTROL_HEIGHT)
            .clip(CONTROL_SHAPE)
            .background(if (connect) colors.accentTonal else colors.tonal)
            .clickable(enabled = enabled, role = Role.Button, onClick = link.onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (link.kind == ReportSheetLinkKind.ISSUES) colors.muted else colors.accentText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            link.label,
            color = content,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (link.badge > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (link.badge > 99) "99+" else link.badge.toString(),
                color = colors.onDanger,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.danger)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        if (link.kind == ReportSheetLinkKind.ASK_AI) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(6.dp).clip(CircleShape).background(colors.ok))
        }
    }
}
