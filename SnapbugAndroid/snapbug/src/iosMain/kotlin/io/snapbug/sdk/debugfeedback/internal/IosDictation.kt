@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.debugfeedback.platform.IosLiveNoteRecorder
import kotlinx.cinterop.ObjCAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionDenied
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSSelectorFromString
import platform.UIKit.*
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** [IosLiveNoteRecorder] as a [DictationRecorder]: an empty file counts as nothing recorded. */
internal class IosDictationRecorder : DictationRecorder {
    private val recorder = IosLiveNoteRecorder()

    override fun start(onPcm: ((ByteArray) -> Unit)?): Boolean = recorder.start(onPcm)

    override fun stop(): String? {
        val path = recorder.stop() ?: return null
        if (isNonEmptyFile(path)) return path
        NSFileManager.defaultManager.removeItemAtPath(path, null)
        return null
    }

    override fun cancel() = recorder.cancel()

    override fun level(): Float = recorder.level()
}

private fun isNonEmptyFile(path: String): Boolean {
    val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return false
    return ((attrs[NSFileSize] as? NSNumber)?.longLongValue ?: 0L) > 0L
}

/** Runs [onGranted] on the main thread once the microphone is allowed; asks if it was never asked. */
internal fun withMicPermission(onGranted: () -> Unit, onDenied: () -> Unit) {
    val session = AVAudioSession.sharedInstance()
    when (session.recordPermission()) {
        AVAudioSessionRecordPermissionGranted -> onGranted()
        AVAudioSessionRecordPermissionDenied -> onDenied()
        else -> session.requestRecordPermission { granted ->
            dispatch_async(dispatch_get_main_queue()) { if (granted) onGranted() else onDenied() }
        }
    }
}

/**
 * Voice input of one UIKit text field: a mic button for the field's right side ([attach]) with
 * the same glyphs as the report sheet (mic, red stop while recording, a spinner while the text is
 * on its way). The text comes from the desktop, so without a connection the mic is hidden (a
 * recording in progress keeps it). The transcript goes after the typed text with [separator];
 * [onMessage] shows a refusal (no microphone, nothing recognized).
 *
 * [read]/[write] reach the field's value — the host keeps its own draft in step in [write].
 */
internal class IosFieldDictation(
    scope: CoroutineScope,
    read: () -> String,
    write: (String) -> Unit,
    private val onMessage: (String) -> Unit,
    separator: String = " ",
) {
    val controller: DictationController = sdkDictationController(
        scope = scope,
        recorder = IosDictationRecorder(),
        read = read,
        write = write,
        separator = separator,
        onStartFailed = { onMessage(Strings.recordingStartFailed) },
        onNoText = { failure -> onMessage(failure ?: Strings.transcriptionFailed) },
    )

    private val tap = MicTap { toggle() }
    private var field: UITextField? = null
    private var connected = false

    val button: UIButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
        setFrame(CGRectMake(0.0, 0.0, 40.0, 32.0))
        addTarget(tap, NSSelectorFromString("tapped"), UIControlEventTouchUpInside)
    }

    private val spinner = UIActivityIndicatorView(activityIndicatorStyle = UIActivityIndicatorViewStyleMedium).apply {
        setFrame(CGRectMake(0.0, 0.0, 40.0, 32.0))
        hidesWhenStopped = true
    }

    private val accessory: UIView = UIView(frame = CGRectMake(0.0, 0.0, 40.0, 32.0)).apply {
        addSubview(button)
        addSubview(spinner)
    }

    init {
        val connection = runCatching { Snapbug.instance?.connectionState }.getOrNull() ?: MutableStateFlow(null)
        scope.launch {
            combine(connection, controller.state) { c, s -> Triple(c is SnapbugConnectionState.Connected, s.recording, s.transcribing) }
                .distinctUntilChanged()
                .collect { (isConnected, _, _) ->
                    connected = isConnected
                    apply()
                }
        }
    }

    /** Puts the mic on [textField]'s right; call again when the host rebuilds its field. */
    fun attach(textField: UITextField) {
        field = textField
        textField.rightView = accessory
        apply()
    }

    fun toggle() {
        if (controller.isRecording) {
            controller.stop()
            return
        }
        withMicPermission(
            onGranted = {
                // The text arrives into the field by itself: the keyboard only covers it.
                field?.resignFirstResponder()
                controller.start()
            },
            onDenied = { onMessage(Strings.micPermissionDenied) },
        )
    }

    /** Before a send: what the field shows is what goes out. */
    fun stopKeepingShownText() = controller.stopKeepingShownText()

    fun discard() = controller.discard()

    private fun apply() {
        val s = controller.state.value
        val waiting = s.transcribing && !s.recording
        field?.rightViewMode = if (connected || s.recording || s.transcribing) {
            UITextFieldViewMode.UITextFieldViewModeAlways
        } else {
            UITextFieldViewMode.UITextFieldViewModeNever
        }
        button.hidden = waiting
        if (waiting) spinner.startAnimating() else spinner.stopAnimating()
        button.setImage(
            UIImage.systemImageNamed(
                if (s.recording) "stop.circle.fill" else "mic.fill",
                withConfiguration = UIImageSymbolConfiguration.configurationWithPointSize(if (s.recording) 22.0 else 16.0),
            ),
            forState = UIControlStateNormal,
        )
        button.tintColor = if (s.recording) SnapbugError else UIColor.secondaryLabelColor
        button.accessibilityLabel = if (s.recording) Strings.a11yStopVoice else Strings.a11yRecordVoice
    }
}

/** UIKit target-action needs an Objective-C object; the field helper keeps this one alive. */
private class MicTap(private val onTap: () -> Unit) : NSObject() {
    @ObjCAction
    fun tapped() = onTap()
}
