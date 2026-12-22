package io.snapbug.sdk.debugfeedback.internal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.snapbug.sdk.R
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.tokens.SnapbugColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** [LiveNoteRecorder] as a [DictationRecorder]; every recording gets the file name from [fileName]. */
internal class AndroidDictationRecorder(
    private val context: Context,
    private val fileName: () -> String,
) : DictationRecorder {
    private val recorder = LiveNoteRecorder()

    override fun start(onPcm: ((ByteArray) -> Unit)?): Boolean = recorder.start(context, fileName(), onPcm) != null

    override fun stop(): String? {
        val file = recorder.stop() ?: return null
        if (file.exists() && file.length() > 0) return file.absolutePath
        file.delete()
        return null
    }

    override fun cancel() = recorder.cancel()

    override fun level(): Float = recorder.level()
}

/**
 * Voice input of one text field ([rememberFieldDictation]): the controller, its state, and
 * whether a mic makes sense now — the text comes from the desktop, so without a connection the
 * mic is hidden (a recording in progress keeps it).
 */
internal class FieldDictation(
    val controller: DictationController,
    private val ui: State<DictationUi>,
    private val connection: State<SnapbugConnectionState?>,
    private val askPermission: () -> Unit,
    private val hasPermission: () -> Boolean,
) {
    val state: DictationUi get() = ui.value

    /** Read-only while live text is coming into the field. */
    val locked: Boolean get() = ui.value.locked

    val visible: Boolean
        get() = connection.value is SnapbugConnectionState.Connected || ui.value.recording || ui.value.transcribing

    fun toggle() {
        when {
            controller.isRecording -> controller.stop()
            !hasPermission() -> askPermission()
            else -> controller.start()
        }
    }

    /** Before a send: what the field shows is what goes out. */
    fun stopKeepingShownText() = controller.stopKeepingShownText()
}

/**
 * Voice input into a text field whose value is [text] and which changes through [onTextChange]:
 * the transcript goes after the typed text with [separator]. The recording is dropped when the
 * field leaves the screen. Pair with [DictationMicButton] and `readOnly = dictation.locked`.
 */
@Composable
internal fun rememberFieldDictation(
    text: String,
    onTextChange: (String) -> Unit,
    separator: String = " ",
): FieldDictation {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The controller reads the field between recompositions: what it wrote last is the field's value.
    val mirror = remember { arrayOf(text) }
    mirror[0] = text
    val sink = remember { arrayOf(onTextChange) }
    sink[0] = onTextChange
    val controller = remember {
        sdkDictationController(
            scope = scope,
            recorder = AndroidDictationRecorder(context.applicationContext) { "dictation_${UUID.randomUUID()}" },
            read = { mirror[0] },
            write = { value ->
                mirror[0] = value
                sink[0](value)
            },
            separator = separator,
            onStartFailed = { Toast.makeText(context, Strings.recordingStartFailed, Toast.LENGTH_SHORT).show() },
            onNoText = { failure ->
                Toast.makeText(
                    context,
                    failure ?: Strings.transcriptionFailed,
                    if (failure != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
    DisposableEffect(controller) { onDispose { controller.discard() } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.start() else Toast.makeText(context, Strings.micPermissionDenied, Toast.LENGTH_SHORT).show()
    }
    val connectionFlow: StateFlow<SnapbugConnectionState?> = remember {
        runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
    }
    val connection = connectionFlow.collectAsState()
    val ui = controller.state.collectAsState()
    return remember(controller) {
        FieldDictation(
            controller = controller,
            ui = ui,
            connection = connection,
            askPermission = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
            hasPermission = {
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            },
        )
    }
}

/**
 * The microphone of a text field, the same look as the report sheet's: a mic glyph, a red stop
 * while recording, a spinner while the text is on its way. Nothing when [FieldDictation.visible]
 * is false — check it before giving the field a trailing slot.
 */
@Composable
internal fun DictationMicButton(dictation: FieldDictation, modifier: Modifier = Modifier) {
    if (!dictation.visible) return
    val state = dictation.state
    val waiting = state.transcribing && !state.recording
    IconButton(onClick = dictation::toggle, enabled = !waiting, modifier = modifier) {
        if (waiting) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = SnapbugColors.textSecondary)
        } else {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (state.recording) SnapbugColors.error else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(if (state.recording) R.drawable.snapbug_ic_stop else R.drawable.snapbug_ic_mic),
                    contentDescription = if (state.recording) Strings.a11yStopVoice else Strings.a11yRecordVoice,
                    tint = if (state.recording) SnapbugColors.onError else SnapbugColors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** The trailing slot for a field with dictation: null when the mic is hidden, so the field keeps its width. */
internal fun dictationTrailingIcon(dictation: FieldDictation): (@Composable () -> Unit)? =
    if (dictation.visible) ({ DictationMicButton(dictation) }) else null
